package wiki.creeper.harbor.world.treasure;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;

@Testcontainers(disabledWithoutDocker = true)
class TreasureJournalIT {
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
        var loader = TreasureJournalIT.class.getClassLoader();
        for (var module : List.of("common", "core", "world")) {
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

    private static final LedgerWriter LEDGER =
            new LedgerWriter(Map.of(Currency.GOLD, new SeasonBalanceStore(new SeasonId(1))));

    private static TreasureJournal.Letter letter(UUID player, String ref, byte code) {
        return new TreasureJournal.Letter(
                ref,
                c -> {
                    // Use production inserts without invoking a running Paper server's item
                    // description codec, then attach a unique payload on the same connection.
                    assertTrue(
                            MailManager.insert(
                                    c, player, 1, "item", null, 0, "treasure", ref, false, null));
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET item_data=? WHERE uuid=? AND source='treasure' AND ref_id=?")) {
                        ps.setBytes(1, new byte[] {code});
                        ps.setString(2, player.toString());
                        ps.setString(3, ref);
                        assertEquals(1, ps.executeUpdate());
                    }
                });
    }

    private static CompletableFuture<Void> settle(
            UUID player, UUID map, long gold, boolean barrel, boolean fail) {
        String salvage = "salvage:" + map;
        var item = letter(player, "treasure:" + map + ":0", (byte) 1);
        var extra = letter(player, salvage, (byte) (barrel ? 2 : 3));
        SqlConsumer settlement =
                TreasureJournal.settlement(
                        map,
                        player,
                        1,
                        "harbor:region/harbor",
                        barrel ? "floating_barrel" : "old_pier_sand",
                        barrel ? "floating" : "common",
                        gold,
                        List.of(
                                item,
                                fail
                                        ? new TreasureJournal.Letter(
                                                salvage,
                                                c -> {
                                                    assertFalse(c.getAutoCommit());
                                                    throw new SQLException(
                                                            "injected failure writing the second mail");
                                                })
                                        : extra));
        if (gold == 0) return db.asyncVoid(settlement);
        return db.asyncVoid(
                c ->
                        LEDGER.applyAll(
                                c,
                                List.of(
                                        new LedgerEntry(
                                                player,
                                                Currency.GOLD,
                                                gold,
                                                LedgerReason.TREASURE,
                                                map.toString())),
                                settlement));
    }

    private static void verify(UUID owner, int claims, long gold, boolean barrel)
            throws SQLException {
        db.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT (SELECT COUNT(*) FROM treasure_claim WHERE uuid=?),"
                                            + " (SELECT COUNT(*) FROM ledger WHERE uuid=? AND reason='TREASURE'),"
                                            + " (SELECT COALESCE(SUM(gold),0) FROM player_season WHERE uuid=?),"
                                            + " COUNT(*),COUNT(DISTINCT ref_id),COALESCE(SUM(ORD(item_data)),0)"
                                            + " FROM mailbox WHERE uuid=? AND source='treasure' AND state='UNCLAIMED'")) {
                        for (int i = 1; i <= 4; i++) ps.setString(i, owner.toString());
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            assertEquals(claims, rs.getInt(1));
                            assertEquals(gold == 0 ? 0 : claims, rs.getInt(2));
                            assertEquals(gold, rs.getLong(3));
                            assertEquals(claims * 2, rs.getInt(4));
                            assertEquals(claims * 2, rs.getInt(5));
                            assertEquals(claims * (barrel ? 3 : 4), rs.getInt(6));
                        }
                    }
                    assertEquals(!barrel && claims > 0, TreasureJournal.latest(c, owner, 1) > 0);
                    var totals = TreasureJournal.totals(c, owner, 1);
                    assertEquals(barrel ? 0 : claims, totals.digs());
                    assertEquals(barrel ? claims : 0, totals.barrels());
                    var other = TreasureJournal.totals(c, owner, 2);
                    assertEquals(0, other.digs() + other.barrels());
                });
    }

    @Test
    void aBarrelAndTwoMapsAreCountedSeparatelyEvenWithNoGold() throws SQLException {
        UUID owner = UUID.randomUUID();
        settle(owner, UUID.randomUUID(), 0, false, false).join();
        settle(owner, UUID.randomUUID(), 0, true, false).join();
        settle(owner, UUID.randomUUID(), 0, false, false).join();
        db.txVoid(
                c -> {
                    var totals = TreasureJournal.totals(c, owner, 1);
                    assertEquals(2, totals.digs());
                    assertEquals(1, totals.barrels());
                });
    }

    @Test
    void failingSecondLetterRollsEverythingBackAndCrashAfterCommitLeavesBothRewards()
            throws SQLException {
        for (boolean barrel : List.of(false, true)) {
            for (long gold : List.of(0L, 137L)) {
                UUID owner = UUID.randomUUID(), map = UUID.randomUUID();
                assertThrows(
                        CompletionException.class,
                        () -> settle(owner, map, gold, barrel, true).join());
                verify(owner, 0, 0, barrel);
                settle(owner, map, gold, barrel, false).join();
                // Skip the entire main-thread callback, as if the process stopped after commit.
                verify(owner, 1, gold, barrel);
                assertThrows(
                        CompletionException.class,
                        () -> settle(owner, map, gold, barrel, false).join());
                UUID other = UUID.randomUUID();
                assertThrows(
                        CompletionException.class,
                        () -> settle(other, map, gold, barrel, false).join());
                verify(other, 0, 0, barrel);
                verify(owner, 1, gold, barrel);
            }
        }
    }

    @Test
    void secondConnectionSeesNoPaymentOrPartialMailBeforeCommit() throws Exception {
        UUID owner = UUID.randomUUID(), map = UUID.randomUUID();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = letter(owner, "treasure:" + map + ":0", (byte) 1);
        var last = letter(owner, "salvage:" + map, (byte) 3);
        var blocked =
                new TreasureJournal.Letter(
                        last.refId(),
                        c -> {
                            last.enqueue().accept(c);
                            entered.countDown();
                            try {
                                if (!release.await(30, TimeUnit.SECONDS))
                                    throw new SQLException("timeout");
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                throw new SQLException(ex);
                            }
                        });
        var work =
                db.asyncVoid(
                        c ->
                                LEDGER.applyAll(
                                        c,
                                        List.of(
                                                new LedgerEntry(
                                                        owner,
                                                        Currency.GOLD,
                                                        295,
                                                        LedgerReason.TREASURE,
                                                        map.toString())),
                                        TreasureJournal.settlement(
                                                map,
                                                owner,
                                                1,
                                                "harbor:region/harbor",
                                                "old_pier_sand",
                                                "common",
                                                295,
                                                List.of(first, blocked))));
        try {
            assertTrue(entered.await(30, TimeUnit.SECONDS));
            assertFalse(work.isDone());
            verify(owner, 0, 0, false);
        } finally {
            release.countDown();
        }
        work.join();
        verify(owner, 1, 295, false);
    }

    @Test
    void simultaneousClaimsDoNotSplitOrDuplicateTheReward() throws SQLException {
        UUID owner = UUID.randomUUID(), map = UUID.randomUUID();
        var one = settle(owner, map, 77, false, false).handle((v, e) -> e == null);
        var two = settle(owner, map, 77, false, false).handle((v, e) -> e == null);
        assertNotEquals(one.join(), two.join());
        verify(owner, 1, 77, false);
    }
}
