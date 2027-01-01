package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.db.WriteBehindQueue;

@Testcontainers(disabledWithoutDocker = true)
class PendingMailIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static Database db;

    @BeforeAll
    static void setup() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var pool = new HikariDataSource(cfg);
        db = Database.wrap(pool);
        var loader = PendingMailIT.class.getClassLoader();
        for (var module : List.of("common", "core")) {
            Migrations.migrate(pool, module, loader);
        }
        // Economy owns the mailbox schema and is not a runtime dependency of this module.
        URL resources = Path.of("..", "harbor-economy", "src", "main", "resources").toUri().toURL();
        try (var schema = new URLClassLoader(new URL[] {resources}, loader)) {
            Migrations.migrate(
                    pool,
                    "economy",
                    loader.getResource("db/migration/economy/V1__economy.sql") == null
                            ? schema
                            : loader);
        }
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    @Test
    void lookupRequiresTheFullRecipientKeyAndALiveUnclaimedItem() throws SQLException {
        UUID owner = UUID.randomUUID();
        String source = "treasure", ref = "salvage:" + UUID.randomUUID();
        db.txVoid(
                c -> {
                    var data = new byte[] {1, 2, 3};
                    MailManager.insert(c, owner, 1, "item", null, 0, source, ref, false, null);
                    MailManager.insert(c, owner, 1, "item", null, 0, source, "held", true, null);
                    MailManager.insert(c, owner, 1, "gold", null, 25, source, "gold", false, null);
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                    // Attach opaque test bytes separately. The real insert logs a description
                    // using the Paper server's item codec when bytes are already present.
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET item_data=? WHERE uuid=? AND kind='item'")) {
                        ps.setBytes(1, data);
                        ps.setString(2, owner.toString());
                        assertEquals(2, ps.executeUpdate());
                    }
                    assertTrue(
                            MailManager.pendingItem(c, UUID.randomUUID(), source, ref).isEmpty());
                    assertTrue(MailManager.pendingItem(c, owner, "auction_won", ref).isEmpty());
                    for (var other : List.of("held", "absent", "gold")) {
                        assertTrue(MailManager.pendingItem(c, owner, source, other).isEmpty());
                    }
                    var mail = MailManager.pendingItem(c, owner, source, ref).orElseThrow();
                    assertArrayEquals(
                            data,
                            java.util.Base64.getDecoder()
                                    .decode(java.util.Objects.requireNonNull(mail.itemData())));
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET expires_at=NOW()-INTERVAL 1 DAY WHERE id=?")) {
                        ps.setLong(1, mail.id());
                        ps.executeUpdate();
                    }
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET expires_at=NULL,state='CLAIMED' WHERE id=?")) {
                        ps.setLong(1, mail.id());
                        ps.executeUpdate();
                    }
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                });
    }

    @Test
    void rewardRetryIsQueuedBeforeReleaseEvenWithTheMainThreadPaused() throws SQLException {
        UUID owner = UUID.randomUUID();
        String source = "quest", ref = "test:1";
        try (var queue = new WriteBehindQueue(db, Duration.ofHours(1), 100)) {
            var rewards = new RewardMail(queue);
            var fail = new AtomicBoolean(true);
            var write = new CompletableFuture<Boolean>();
            var stored =
                    rewards.submit(
                            owner,
                            source,
                            ref,
                            () -> write,
                            c -> {
                                if (fail.get()) throw new SQLException("Temporary row failure");
                                MailRows.insert(
                                        c,
                                        owner,
                                        1,
                                        "item",
                                        new byte[] {3},
                                        0,
                                        source,
                                        ref,
                                        false,
                                        null);
                            });
            var main = new ArrayList<Runnable>();
            var receipt = stored.thenAcceptAsync(added -> assertFalse(added), main::add);
            var observed = stored.thenApply(added -> queue.pendingCount());
            assertFalse(stored.isDone());
            write.completeExceptionally(new SQLException("First insert failed"));
            assertEquals(1, observed.join());
            assertFalse(receipt.isDone());
            queue.flush();
            assertEquals(1, queue.pendingCount());
            assertEquals(0, queue.stats().dropped());
            fail.set(false);
            queue.flushNow("player:" + UUID.randomUUID() + ":");
            assertEquals(1, queue.pendingCount());
            queue.flushNow("player:" + owner + ":");
            assertEquals(0, queue.pendingCount());
            assertEquals(1, count(owner, source, ref));
            assertFalse(receipt.isDone());
            main.getFirst().run();
            receipt.join();
        }
    }

    @Test
    void shutdownQueuesInflightAndLateRewardsWithoutWaitingForTheMainThread() throws SQLException {
        UUID owner = UUID.randomUUID();
        var write = new CompletableFuture<Boolean>();
        CompletableFuture<Boolean> stored;
        try (var queue = new WriteBehindQueue(db, Duration.ofHours(1), 100)) {
            var rewards = new RewardMail(queue);
            var insert = letter(owner, "starter_ship", "deed:1");
            stored = rewards.submit(owner, "starter_ship", "deed:1", () -> write, insert);
            assertFalse(
                    rewards.submit(owner, "starter_ship", "deed:1", () -> fail("Duplicate"), insert)
                            .join());
            rewards.prepareShutdown();
            assertEquals(1, queue.pendingCount());
            assertFalse(
                    rewards.submit(
                                    owner,
                                    "quest",
                                    "deed:1",
                                    () -> fail("Cannot start a new insert during shutdown"),
                                    letter(owner, "quest", "deed:1"))
                            .join());
            assertEquals(2, queue.pendingCount());
            db.txVoid(insert);
        }
        write.completeExceptionally(new SQLException("Lost acknowledgement"));
        assertFalse(stored.join());
        assertEquals(1, count(owner, "starter_ship", "deed:1"));
        assertEquals(1, count(owner, "quest", "deed:1"));
    }

    @Test
    void committedRewardHasOneReceiptAndARejectedDispatchIsRetryable() throws SQLException {
        UUID owner = UUID.randomUUID();
        try (var queue = new WriteBehindQueue(db, Duration.ofHours(1), 100)) {
            var rewards = new RewardMail(queue);
            var insert = letter(owner, "quest", "key");
            for (boolean expected : List.of(true, false)) {
                var result =
                        rewards.submit(
                                owner,
                                "quest",
                                "key",
                                () ->
                                        db.async(
                                                c ->
                                                        MailRows.insert(
                                                                c,
                                                                owner,
                                                                1,
                                                                "item",
                                                                new byte[] {1},
                                                                0,
                                                                "quest",
                                                                "key",
                                                                false,
                                                                null)),
                                insert);
                assertEquals(expected, result.join());
            }
            assertEquals(0, queue.pendingCount());
            assertFalse(
                    rewards.submit(
                                    owner,
                                    "quest",
                                    "key",
                                    () -> {
                                        throw new java.util.concurrent.RejectedExecutionException();
                                    },
                                    insert)
                            .join());
            assertEquals(1, queue.pendingCount());
            queue.flushNow("player:" + owner + ":");
            assertEquals(1, count(owner, "quest", "key"));
        }
    }

    @Test
    void friendLetterChecksRecipientPreferenceAndQuotaAgainAfterPreview() throws Exception {
        String social =
                Files.readString(
                        Path.of(
                                "..",
                                "harbor-social",
                                "src",
                                "main",
                                "resources",
                                "db",
                                "migration",
                                "social",
                                "V1__social.sql"));
        UUID captain = UUID.randomUUID(), mate = UUID.randomUUID(), other = UUID.randomUUID();
        LocalDate today = LocalDate.of(2026, 12, 29);
        db.txVoid(
                c -> {
                    // Use the real social table definitions without adding a Core plugin
                    // dependency.
                    try (var statement = c.createStatement()) {
                        for (var sql : social.replaceAll("(?m)^--.*$", "").split(";", -1)) {
                            String q = sql.strip();
                            if (q.startsWith("CREATE TABLE social_friend (")
                                    || q.startsWith("CREATE TABLE social_block (")) {
                                statement.execute(
                                        q.replace("CREATE TABLE", "CREATE TEMPORARY TABLE"));
                            }
                        }
                    }
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO players(uuid,name) VALUES (?,'Captain'),(?,'Mate'),(?,'NewMate')")) {
                        ps.setString(1, captain.toString());
                        ps.setString(2, mate.toString());
                        ps.setString(3, other.toString());
                        ps.executeUpdate();
                    }
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO social_friend(a,b) VALUES (?,?),(?,?)")) {
                        ps.setString(1, captain.toString());
                        ps.setString(2, mate.toString());
                        ps.setString(3, other.toString());
                        ps.setString(4, captain.toString());
                        ps.executeUpdate();
                    }
                    var preview = FriendPost.contacts(c, captain, today);
                    assertTrue(preview.accepts());
                    assertEquals(2, preview.friends().size());
                    assertEquals(mate, preview.named("mate").orElseThrow().uuid());
                    assertEquals(1, preview.remaining(1));

                    // Both players are friends. A mismatched UUID must still fail without spending
                    // quota.
                    assertTrue(
                            FriendPost.deliver(
                                            c, captain, "Captain", "NewMate", "hi", 1, today, 1,
                                            mate)
                                    .isEmpty());
                    FriendPost.accept(c, mate, false);
                    assertFalse(FriendPost.contacts(c, mate, today).accepts());
                    assertTrue(
                            FriendPost.deliver(
                                            c, captain, "Captain", "Mate", "hi", 1, today, 1, mate)
                                    .isEmpty());
                    FriendPost.accept(c, mate, true);
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO social_block(owner,target) VALUES (?,?)")) {
                        ps.setString(1, other.toString());
                        ps.setString(2, captain.toString());
                        ps.executeUpdate();
                    }
                    assertTrue(FriendPost.contacts(c, captain, today).named("NewMate").isEmpty());
                    assertTrue(
                            FriendPost.deliver(
                                            c, captain, "Captain", "NewMate", "hi", 1, today, 1,
                                            other)
                                    .isEmpty());
                    assertEquals(1, FriendPost.contacts(c, captain, today).remaining(1));

                    String body = "안녕\n<gold>친구";
                    assertEquals(
                            mate,
                            FriendPost.deliver(
                                            c, captain, "Captain", "Mate", body, 1, today, 1, mate)
                                    .orElseThrow());
                    assertEquals(0, FriendPost.contacts(c, captain, today).remaining(1));
                    assertTrue(
                            FriendPost.deliver(c, captain, "Captain", "Mate", "again", 1, today, 1)
                                    .isEmpty());
                    assertEquals(
                            1, FriendPost.contacts(c, captain, today.plusDays(1)).remaining(1));
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT letter_body FROM mailbox WHERE uuid=? AND source='friend'")) {
                        ps.setString(1, mate.toString());
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            assertEquals(body, rs.getString(1));
                            assertFalse(rs.next());
                        }
                    }
                });
    }

    private static WriteBehindQueue.Durable letter(UUID owner, String source, String ref) {
        return c ->
                MailRows.insert(c, owner, 1, "item", new byte[] {1}, 0, source, ref, false, null);
    }

    private static int count(UUID owner, String source, String ref) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM mailbox WHERE uuid=? AND source=? AND ref_id=?")) {
                        ps.setString(1, owner.toString());
                        ps.setString(2, source);
                        ps.setString(3, ref);
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            return rs.getInt(1);
                        }
                    }
                });
    }

    @Test
    void lettersKeepTheirInstantAcrossSessionZones() throws SQLException {
        var owner = UUID.randomUUID();
        var created = java.time.Instant.parse("2027-01-01T03:20:00.123Z");
        var expiry = java.time.Instant.parse("2027-01-01T15:01:00Z");
        db.txVoid(
                c -> {
                    try (var st = c.createStatement()) {
                        try {
                            st.execute("SET time_zone='+00:00'");
                            try (var ps =
                                    c.prepareStatement(
                                            "INSERT INTO mailbox(uuid,season,kind,source,state,letter_sender,letter_body,created_at,expires_at) VALUES(?,1,'letter','pearl_receipt','LETTER','sender','body','2027-01-01 03:20:00.123','2027-01-01 15:01:00')")) {
                                ps.setString(1, owner.toString());
                                ps.executeUpdate();
                            }
                            var seoul = java.time.ZoneId.of("Asia/Seoul");
                            for (String zone : List.of("+00:00", "+09:00", "-05:00")) {
                                st.execute("SET time_zone='" + zone + "'");
                                var letter = PostOffice.loadLetters(c, owner, false, 0).getFirst();
                                assertEquals(created, letter.date());
                                assertEquals(expiry, letter.expires());
                                assertEquals(12, letter.date().atZone(seoul).getHour());
                                assertEquals(20, letter.date().atZone(seoul).getMinute());
                                assertEquals(2, expiry.atZone(seoul).getDayOfMonth());
                            }
                            try (var ps =
                                    c.prepareStatement(
                                            "UPDATE mailbox SET expires_at=NULL,read_at=NOW() WHERE uuid=?")) {
                                ps.setString(1, owner.toString());
                                ps.executeUpdate();
                            }
                            var archived = PostOffice.loadLetters(c, owner, true, 0).getFirst();
                            assertEquals(created, archived.date());
                            assertNull(archived.expires());
                        } finally {
                            st.execute("SET time_zone=DEFAULT");
                        }
                    }
                });
    }
}
