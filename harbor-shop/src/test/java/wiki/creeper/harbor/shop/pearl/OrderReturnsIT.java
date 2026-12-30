package wiki.creeper.harbor.shop.pearl;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.shop.data.ShopRepository;

@Testcontainers(disabledWithoutDocker = true)
class OrderReturnsIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static HikariDataSource ds;
    private final UUID owner = UUID.randomUUID();
    private final UUID order = UUID.randomUUID();
    private final HarborId item = HarborId.parse("cosmetic/rod_creeper");
    private final HarborId other = HarborId.parse("cosmetic/starter_hat");

    @BeforeAll
    static void setup() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        ds = new HikariDataSource(cfg);
        for (String module : List.of("common", "shop"))
            Migrations.migrate(ds, module, OrderReturnsIT.class.getClassLoader());
    }

    @AfterAll
    static void close() {
        if (ds != null) ds.close();
    }

    @Test
    void checkoutStaysSpentAcrossLinesAndDeadlineChanges() throws SQLException {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var tx = new PearlTx(c, new PearlLedger());
            tx.apply(PearlLedger.Change.credit(owner, 100, LedgerReason.TOPUP, "older", true));
            for (int i = 1; i <= 2; i++) {
                tx.apply(
                        new PearlLedger.Change(
                                owner,
                                100,
                                LedgerReason.TOPUP,
                                "cart#" + i,
                                true,
                                null,
                                null,
                                "cart"));
            }
            try (var s = c.createStatement()) {
                s.executeUpdate(
                        "UPDATE pearl_payment SET prioritize_after=CURRENT_TIMESTAMP(3) WHERE payment_ref='cart'");
                tx.apply(PearlLedger.Change.debit(owner, 100, LedgerReason.SHOP_BUY, "first"));
                s.executeUpdate(
                        "UPDATE pearl_payment SET prioritize_after=TIMESTAMPADD(DAY,1,CURRENT_TIMESTAMP(3)) WHERE payment_ref='cart'");
                tx.apply(PearlLedger.Change.debit(owner, 1, LedgerReason.SHOP_BUY, "second"));
                try (var r =
                        s.executeQuery(
                                "SELECT source_ref,remaining,spent FROM pearl_lot JOIN pearl_payment USING(uuid,payment_ref) WHERE payment_ref IN ('cart','older') ORDER BY lot_id")) {
                    assertTrue(r.next());
                    assertEquals("older", r.getString(1));
                    assertEquals(100, r.getLong(2));
                    assertFalse(r.getBoolean(3));
                    assertTrue(r.next());
                    assertEquals(0, r.getLong(2));
                    assertTrue(r.getBoolean(3));
                    assertTrue(r.next());
                    assertEquals(99, r.getLong(2));
                    assertTrue(r.getBoolean(3));
                }
            }
            c.rollback();
        }
    }

    private void buy(boolean bundle) throws SQLException {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var tx = new PearlTx(c, new PearlLedger());
            tx.apply(PearlLedger.Change.credit(owner, 650, LedgerReason.TOPUP, "paid", true));
            tx.apply(
                    PearlLedger.Change.credit(owner, 150, LedgerReason.PASS_REWARD, "free", false));
            assertTrue(
                    ShopRepository.insertOrder(
                            c,
                            order,
                            owner,
                            bundle ? "BUNDLE" : "COSMETIC",
                            bundle ? "harbor:bundle/test" : item.toString(),
                            500,
                            null));
            tx.purchase(owner, order, 500);
            assertTrue(
                    ShopRepository.insertOwned(
                            c, owner, item, bundle ? "BUNDLE" : "SHOP", "order:" + order));
            if (bundle)
                assertTrue(ShopRepository.insertOwned(c, owner, other, "BUNDLE", "order:" + order));
            OrderReturns.record(c, owner, order, bundle ? 2 : 1, 7);
            c.commit();
        }
    }

    private boolean claim(UUID buyer) throws SQLException {
        try (Connection c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                assertEquals(
                        500,
                        OrderReturns.withdraw(new PearlTx(c, new PearlLedger()), buyer, order));
                c.commit();
                return true;
            } catch (ShopReject ex) {
                c.rollback();
                return false;
            }
        }
    }

    @Test
    void mixedLotsRestoredOnceAndSettingsPersist() throws Exception {
        buy(false);
        assertFalse(claim(UUID.randomUUID()));
        try (var c = ds.getConnection()) {
            var options = new OrderReturns.Options(true, false);
            OrderReturns.settings(c, owner, options);
            assertEquals(options, OrderReturns.list(c, owner).options());
            assertEquals(1, OrderReturns.list(c, owner).items().size());
        }
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> request = () -> claim(owner);
            var results = pool.invokeAll(List.of(request, request));
            assertNotEquals(results.getFirst().get(), results.getLast().get());
        }
        try (var c = ds.getConnection()) {
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
            assertEquals(800, ShopRepository.wallet(c, owner).total());
            assertEquals(650, ShopRepository.wallet(c, owner).paid());
            try (var ps =
                    c.prepareStatement(
                            "SELECT spent FROM pearl_payment WHERE uuid=? AND payment_ref='paid'")) {
                ps.setString(1, owner.toString());
                try (var rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
            }
            assertFalse(ShopRepository.ownsRow(c, owner, item));
            try (var p =
                    c.prepareStatement(
                            "SELECT COUNT(*),SUM(remaining),SUM(remaining=amount) FROM pearl_lot WHERE uuid=?")) {
                p.setString(1, owner.toString());
                try (var r = p.executeQuery()) {
                    assertTrue(r.next());
                    assertEquals(2, r.getInt(1));
                    assertEquals(800, r.getInt(2));
                    assertEquals(2, r.getInt(3));
                }
            }
        }
    }

    @Test
    void firstUsePermanentlyClosesWholeBundle() throws SQLException {
        buy(true);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertTrue(OrderReturns.use(c, owner, other));
            c.commit();
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
        }
        assertFalse(claim(owner));
    }

    @Test
    void expiredReceiptRejectedEvenFromOldMenu() throws SQLException {
        buy(false);
        try (var c = ds.getConnection();
                var p =
                        c.prepareStatement(
                                "UPDATE shop_return_window SET expires_at=NOW(3) WHERE order_id=?")) {
            p.setString(1, order.toString());
            p.executeUpdate();
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
        }
        assertFalse(claim(owner));
    }

    @Test
    void inconsistentDebitRollsBackOwnershipAndLedger() throws SQLException {
        buy(true);
        try (var c = ds.getConnection();
                var p =
                        c.prepareStatement(
                                "UPDATE shop_return_lot SET amount=amount-1 WHERE order_id=?")) {
            p.setString(1, order.toString());
            p.executeUpdate();
        }
        assertFalse(claim(owner));
        try (var c = ds.getConnection()) {
            assertEquals(300, ShopRepository.wallet(c, owner).total());
            assertTrue(ShopRepository.ownsRow(c, owner, item));
            assertTrue(ShopRepository.ownsRow(c, owner, other));
            assertEquals(1, OrderReturns.list(c, owner).items().size());
        }
    }

    @Test
    void returnRestoresPurchaseLimitAndKeepsUnrelatedItem() throws SQLException {
        buy(false);
        try (var c = ds.getConnection()) {
            assertTrue(ShopRepository.insertOwned(c, owner, other, "GIFT", "another"));
        }
        assertTrue(claim(owner));
        try (var c = ds.getConnection()) {
            assertTrue(ShopRepository.ownsRow(c, owner, other));
            assertEquals(0, ShopRepository.countOrders(c, owner, "COSMETIC", item.toString()));
        }
    }

    @Test
    void useAndReturnCannotBothWin() throws Exception {
        buy(false);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var use =
                    pool.submit(
                            () -> {
                                try (var c = ds.getConnection()) {
                                    c.setAutoCommit(false);
                                    boolean result = OrderReturns.use(c, owner, item);
                                    c.commit();
                                    return result;
                                }
                            });
            var refund = pool.submit(() -> claim(owner));
            assertNotEquals(use.get(), refund.get());
        }
    }

    @Test
    void legacyAndGiftGrantsNeverAppearAndPartialBundleRemainsIntact() throws SQLException {
        try (var c = ds.getConnection()) {
            assertTrue(ShopRepository.insertOwned(c, owner, item, "GIFT", "gift"));
            assertTrue(
                    ShopRepository.insertOrder(
                            c, UUID.randomUUID(), owner, "COSMETIC", item.toString(), 100, null));
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
            c.setAutoCommit(false);
            var tx = new PearlTx(c, new PearlLedger());
            tx.apply(PearlLedger.Change.credit(owner, 800, LedgerReason.TOPUP, "paid", true));
            assertTrue(
                    ShopRepository.insertOrder(
                            c, order, owner, "BUNDLE", "harbor:bundle/first_voyage", 300, null));
            tx.purchase(owner, order, 300);
            assertFalse(ShopRepository.insertOwned(c, owner, item, "BUNDLE", "order:" + order));
            assertTrue(ShopRepository.insertOwned(c, owner, other, "BUNDLE", "order:" + order));
            OrderReturns.record(c, owner, order, 1, 7);
            c.commit();
            assertEquals(1, OrderReturns.list(c, owner).items().size());
            assertEquals(300, OrderReturns.withdraw(tx, owner, order));
            c.commit();
            assertTrue(ShopRepository.ownsRow(c, owner, item));
            assertFalse(ShopRepository.ownsRow(c, owner, other));
            assertEquals(800, ShopRepository.wallet(c, owner).paid());
            assertEquals(
                    0,
                    ShopRepository.countOrders(c, owner, "BUNDLE", "harbor:bundle/first_voyage"));
        }
    }

    @Test
    void blockedWalletOrReversedFundingCannotCashOut() throws SQLException {
        buy(false);
        try (var c = ds.getConnection()) {
            ShopRepository.setLock(c, owner, true, "qa");
            assertFalse(claim(owner));
            ShopRepository.setLock(c, owner, false, null);
            ShopRepository.addDebt(c, owner, 1);
            assertFalse(claim(owner));
            ShopRepository.addDebt(c, owner, -1);
            try (var p =
                    c.prepareStatement(
                            "INSERT INTO purchases(tx_id,uuid,product,kind,state) VALUES('paid',?,'test','pearls','REFUNDED')")) {
                p.setString(1, owner.toString());
                p.executeUpdate();
            }
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
            assertFalse(claim(owner));
        }
    }

    @Test
    void movingOrLosingPartOfAnOrderCannotRefundItsFullPrice() throws SQLException {
        buy(true);
        try (var c = ds.getConnection()) {
            assertTrue(ShopRepository.deleteOwned(c, owner, other));
            assertTrue(ShopRepository.insertOwned(c, owner, other, "ADMIN", "replacement"));
            assertTrue(OrderReturns.list(c, owner).items().isEmpty());
            assertFalse(claim(owner));
        }
    }
}
