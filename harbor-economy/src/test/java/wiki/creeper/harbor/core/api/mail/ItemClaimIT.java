package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
import wiki.creeper.harbor.common.db.WriteBehindQueue;

/** Real schema and the player write queue used by Core, including the reconnect boundaries. */
@Testcontainers(disabledWithoutDocker = true)
class ItemClaimIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final byte[] GIFT = {1, 2, 3, 4};
    private static Database db;

    @BeforeAll
    static void setup() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        HikariDataSource pool = new HikariDataSource(cfg);
        for (String module : java.util.List.of("common", "core", "economy")) {
            Migrations.migrate(pool, module, ItemClaimIT.class.getClassLoader());
        }
        db = Database.wrap(pool);
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    @Test
    void starterMailReportsEachInsertedLineOnceEvenWhenFoundRowsIsEnabled() throws SQLException {
        UUID owner = UUID.randomUUID();
        db.txVoid(
                c -> {
                    for (int line = 0; line < 3; line++) {
                        String ref = "q:region/reo_tools:1:once:m" + line + ":0";
                        assertTrue(
                                MailManager.insert(
                                        c, owner, 1, "item", GIFT, 0, "quest", ref, false, null));
                        assertFalse(
                                MailManager.insert(
                                        c, owner, 1, "item", GIFT, 0, "quest", ref, false, null));
                    }
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM mailbox WHERE uuid=? AND state='UNCLAIMED'")) {
                        ps.setString(1, owner.toString());
                        try (var rows = ps.executeQuery()) {
                            assertTrue(rows.next());
                            assertEquals(3, rows.getInt(1));
                        }
                    }
                });
    }

    private static ItemClaim gift() throws SQLException {
        UUID owner = UUID.randomUUID();
        return db.tx(
                c -> {
                    LetterStore.deliver(c, owner, 1, "item", GIFT, 0, "Harbor", "Gift", 1);
                    try (var st = c.prepareStatement("SELECT id FROM mailbox WHERE uuid=?")) {
                        st.setString(1, owner.toString());
                        try (var rs = st.executeQuery()) {
                            assertTrue(rs.next());
                            return new ItemClaim(owner, rs.getLong(1));
                        }
                    }
                });
    }

    private static void snapshot(Connection c, ItemClaim claim, int value) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO player_inventory (uuid,format,data,server) VALUES (?,1,?,'main') ON DUPLICATE KEY UPDATE data=VALUES(data)")) {
            ps.setString(1, claim.owner().toString());
            ps.setBytes(2, new byte[] {(byte) value});
            ps.executeUpdate();
        }
        claim.acknowledge(c);
    }

    private static void expect(ItemClaim claim, String state, int value) throws SQLException {
        db.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT m.state,m.claimed_at,i.data FROM mailbox m LEFT JOIN player_inventory i ON m.uuid=i.uuid WHERE m.id=? AND m.uuid=?")) {
                        ps.setLong(1, claim.id());
                        ps.setString(2, claim.owner().toString());
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            assertEquals(state, rs.getString(1));
                            assertEquals(state.equals("CLAIMED"), rs.getTimestamp(2) != null);
                            if (value < 0) assertNull(rs.getBytes(3));
                            else assertArrayEquals(new byte[] {(byte) value}, rs.getBytes(3));
                            assertFalse(rs.next());
                        }
                    }
                });
    }

    @Test
    void disconnectBeforeGrantKeepsTheOriginalMail() throws SQLException {
        var receipt = gift();
        assertTrue(db.tx(c -> receipt.reserve(c, GIFT)).booleanValue());
        assertTrue(db.tx(receipt::release).booleanValue());
        assertFalse(db.tx(receipt::release).booleanValue());
        expect(receipt, "UNCLAIMED", -1);
    }

    @Test
    void abandonedReservationAndDelayedCallbackCannotStealAReconnectedClaim() throws SQLException {
        var old = gift();
        assertTrue(db.tx(c -> old.reserve(c, GIFT)).booleanValue());
        assertEquals(0, db.tx(c -> ItemClaim.recover(c, UUID.randomUUID())).intValue());
        assertEquals(1, db.tx(c -> ItemClaim.recover(c, old.owner())).intValue());
        expect(old, "UNCLAIMED", -1);
        var fresh = new ItemClaim(old.owner(), old.id());
        assertTrue(db.tx(c -> fresh.reserve(c, GIFT)).booleanValue());
        assertFalse(db.tx(old::release).booleanValue());
        assertThrows(SQLException.class, () -> db.txVoid(c -> snapshot(c, old, 99)));
        expect(fresh, "CLAIMING", -1);
        db.txVoid(c -> snapshot(c, fresh, 7));
        assertFalse(db.tx(fresh::release).booleanValue());
        assertEquals(0, db.tx(c -> ItemClaim.recover(c, old.owner())).intValue());
        expect(fresh, "CLAIMED", 7);
    }

    @Test
    void inventoryAndClaimRollBackTogetherAfterWriteFailure() throws SQLException {
        var receipt = gift();
        assertTrue(db.tx(c -> receipt.reserve(c, GIFT)).booleanValue());
        assertThrows(
                SQLException.class,
                () ->
                        db.txVoid(
                                c -> {
                                    snapshot(c, receipt, 7);
                                    throw new SQLException("simulate failed player save");
                                }));
        expect(receipt, "CLAIMING", -1);
        assertEquals(1, db.tx(c -> ItemClaim.recover(c, receipt.owner())).intValue());
        expect(receipt, "UNCLAIMED", -1);
    }

    @Test
    void newerQuitSnapshotSupersedesAQueuedClaimAndRetriesAreIdempotent() throws SQLException {
        var receipt = gift();
        assertTrue(db.tx(c -> receipt.reserve(c, GIFT)).booleanValue());
        String prefix = "player:" + receipt.owner() + ":";
        try (var queue = new WriteBehindQueue(db, java.time.Duration.ofHours(1), 100)) {
            queue.enqueue(prefix + "c:inventory", c -> snapshot(c, receipt, 3));
            queue.enqueue(prefix + "c:inventory", c -> snapshot(c, receipt, 4));
            queue.enqueue(
                    prefix + "bad",
                    c -> {
                        throw new SQLException("disconnected");
                    });
            assertThrows(SQLException.class, () -> queue.flushNow(prefix));
            expect(receipt, "CLAIMING", -1);
            queue.enqueue(prefix + "bad", c -> {});
            queue.flushNow(prefix);
            expect(receipt, "CLAIMED", 4);
            queue.enqueue(prefix + "c:inventory", c -> snapshot(c, receipt, 5));
            queue.flushNow(prefix);
            assertEquals(0, queue.pendingCount());
        }
        expect(receipt, "CLAIMED", 5);
        assertFalse(
                db.tx(c -> new ItemClaim(receipt.owner(), receipt.id()).reserve(c, GIFT))
                        .booleanValue());
    }

    @Test
    void twoClaimantsCannotReserveTheSameGift() throws Exception {
        var a = gift();
        var b = new ItemClaim(a.owner(), a.id());
        var ready = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        CompletableFuture<Boolean> first =
                db.async(
                        c -> {
                            boolean ok = a.reserve(c, GIFT);
                            ready.countDown();
                            try {
                                if (!release.await(5, TimeUnit.SECONDS))
                                    throw new SQLException("timeout");
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new SQLException(e);
                            }
                            return ok;
                        });
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        var second = db.async(c -> b.reserve(c, GIFT));
        release.countDown();
        assertTrue(first.get(5, TimeUnit.SECONDS));
        assertFalse(second.get(5, TimeUnit.SECONDS));
        db.txVoid(c -> snapshot(c, a, 1));
        expect(a, "CLAIMED", 1);
    }

    @Test
    void wrongOwnerChangedItemHeldAndExpiredGiftsCannotBeClaimed() throws SQLException {
        var receipt = gift();
        assertFalse(
                db.tx(c -> new ItemClaim(UUID.randomUUID(), receipt.id()).reserve(c, GIFT))
                        .booleanValue());
        assertFalse(db.tx(c -> receipt.reserve(c, new byte[] {0})).booleanValue());
        db.txVoid(
                c -> {
                    try (var st = c.createStatement()) {
                        st.executeUpdate(
                                "UPDATE mailbox SET state='HELD' WHERE id=" + receipt.id());
                        assertFalse(receipt.reserve(c, GIFT));
                        assertEquals(0, ItemClaim.recover(c, receipt.owner()));
                        st.executeUpdate(
                                "UPDATE mailbox SET state='UNCLAIMED',expires_at=CURRENT_TIMESTAMP(3) WHERE id="
                                        + receipt.id());
                        assertFalse(receipt.reserve(c, GIFT));
                    }
                });
        expect(receipt, "UNCLAIMED", -1);
    }

    @Test
    void goldClaimChecksTheExpectedAmountAndCannotSettleAnItem() throws SQLException {
        ItemClaim gift = gift();
        db.txVoid(
                c -> {
                    LetterStore.deliver(c, gift.owner(), 1, "gold", null, 150, "Staff", "Prize", 0);
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT id FROM mailbox WHERE uuid=? AND kind='gold'")) {
                        ps.setString(1, gift.owner().toString());
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            long gold = rs.getLong(1);
                            assertThrows(
                                    wiki.creeper.harbor.common.ledger.LedgerException.class,
                                    () -> LetterStore.claimGold(c, gift.owner(), gift.id(), 150));
                            assertThrows(
                                    wiki.creeper.harbor.common.ledger.LedgerException.class,
                                    () -> LetterStore.claimGold(c, gift.owner(), gold, 100));
                            LetterStore.claimGold(c, gift.owner(), gold, 150);
                            assertThrows(
                                    wiki.creeper.harbor.common.ledger.LedgerException.class,
                                    () -> LetterStore.claimGold(c, gift.owner(), gold, 150));
                        }
                    }
                });
        expect(gift, "UNCLAIMED", -1);
    }
}
