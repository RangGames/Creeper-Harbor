package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlLedger;
import wiki.creeper.harbor.shop.pearl.ShopReject;
import wiki.creeper.harbor.shop.pearl.TestPearlTx;

@Testcontainers(disabledWithoutDocker = true)
class SlimeBallSaleIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static HikariDataSource ds;
    private final UUID owner = UUID.randomUUID();
    private final UUID order = UUID.randomUUID();

    @BeforeAll
    static void setup() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        ds = new HikariDataSource(cfg);
        for (String module : List.of("common", "shop"))
            Migrations.migrate(ds, module, SlimeBallSaleIT.class.getClassLoader());
    }

    @AfterAll
    static void close() {
        if (ds != null) ds.close();
    }

    @Test
    void chargeAndDeliveryAreAtomic() throws SQLException {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var tx = TestPearlTx.open(c);
            tx.apply(PearlLedger.Change.credit(owner, 1, LedgerReason.TOPUP, "test", true));
            c.commit();
            assertThrows(
                    SQLException.class,
                    () ->
                            SlimeBallSale.checkout(
                                    TestPearlTx.open(c),
                                    owner,
                                    order,
                                    db -> {
                                        throw new SQLException("Delivery unavailable");
                                    }));
            c.rollback();
            assertEquals(1, ShopRepository.wallet(c, owner).total());
            var deliveries = new java.util.concurrent.atomic.AtomicInteger();
            SlimeBallSale.checkout(
                    TestPearlTx.open(c), owner, order, db -> deliveries.incrementAndGet());
            c.commit();
            assertEquals(0, ShopRepository.wallet(c, owner).total());
            assertThrows(
                    ShopReject.class,
                    () ->
                            SlimeBallSale.checkout(
                                    TestPearlTx.open(c),
                                    owner,
                                    order,
                                    db -> deliveries.incrementAndGet()));
            c.rollback();
            assertThrows(
                    LedgerException.class,
                    () ->
                            SlimeBallSale.checkout(
                                    TestPearlTx.open(c),
                                    owner,
                                    UUID.randomUUID(),
                                    db -> deliveries.incrementAndGet()));
            c.rollback();
            assertEquals(1, deliveries.get());
            assertEquals(1, ShopRepository.countOrders(c, owner, "ITEM", "minecraft:slime_ball"));
            c.rollback();
        }
    }
}
