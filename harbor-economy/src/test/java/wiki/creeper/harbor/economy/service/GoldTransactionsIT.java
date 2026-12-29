package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;

/** Check fractional gold using the same MariaDB migrations and ledger as a live sale. */
@Testcontainers(disabledWithoutDocker = true)
class GoldTransactionsIT {
    @Container
    static final MariaDBContainer DB =
            new MariaDBContainer(System.getProperty("harbor.test.mariadb", "mariadb:11.4"));

    private static final LedgerWriter LEDGER =
            new LedgerWriter(Map.of(Currency.GOLD, new SeasonBalanceStore(new SeasonId(1))));

    private static Database db;

    @BeforeAll
    static void setup() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        cfg.setMaximumPoolSize(16);
        cfg.addDataSourceProperty("useServerPrepStmts", "true");
        cfg.addDataSourceProperty("cachePrepStmts", "true");
        db = Database.wrap(new HikariDataSource(cfg));
        for (String module : List.of("common", "core", "economy")) {
            Migrations.migrate(db.dataSource(), module, GoldTransactionsIT.class.getClassLoader());
        }
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    private static UUID player(long gold) {
        UUID id = UUID.randomUUID();
        assertTrue(
                LEDGER.post(
                                db,
                                new LedgerEntry(
                                        id, Currency.GOLD, gold, LedgerReason.ADMIN_GRANT, "setup"))
                        .isOk());
        return id;
    }

    private static void bind(java.sql.PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object value = args[i];
            ps.setObject(i + 1, value instanceof UUID ? value.toString() : value);
        }
    }

    private static String value(String sql, Object... args) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps = c.prepareStatement(sql)) {
                        bind(ps, args);
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next(), sql);
                            return rs.getString(1);
                        }
                    }
                });
    }

    private static void update(String sql, Object... args) throws SQLException {
        db.txVoid(
                c -> {
                    try (var ps = c.prepareStatement(sql)) {
                        bind(ps, args);
                        assertEquals(1, ps.executeUpdate(), sql);
                    }
                });
    }

    private static long balance(UUID id) throws SQLException {
        return Long.parseLong(
                value("SELECT gold FROM player_season WHERE uuid = ? AND season = 1", id));
    }

    @Test
    void carriesBorrowSetAndRollback() throws Exception {
        UUID id = player(7);
        var first = new LedgerEntry(id, Currency.GOLD, 3, LedgerReason.FISH_SELL, "a", 75);
        var second = new LedgerEntry(id, Currency.GOLD, 0, LedgerReason.FISH_SELL, "b", 45);
        assertTrue(LEDGER.post(db, first).isOk());
        assertFalse(LEDGER.post(db, first).isOk());
        assertFalse(
                LEDGER.postAll(
                                db,
                                List.of(second),
                                c -> {
                                    throw new wiki.creeper.harbor.common.ledger.LedgerException(
                                            LedgerError.REJECTED, "cancel");
                                })
                        .isOk());
        assertEquals(10, balance(id));
        assertEquals("75", value("SELECT gold_cents FROM player_season WHERE uuid=?", id));
        assertTrue(LEDGER.post(db, second).isOk());
        assertEquals(11, balance(id));
        assertEquals("20", value("SELECT gold_cents FROM player_season WHERE uuid=?", id));
        assertEquals(
                "1120", value("SELECT SUM(delta*100+cent_delta) FROM ledger WHERE uuid=?", id));
        assertFalse(
                LEDGER.post(
                                db,
                                new LedgerEntry(
                                        id, Currency.GOLD, -11, LedgerReason.ADMIN_TAKE, null, -21))
                        .isOk());
        assertTrue(
                LEDGER.post(
                                db,
                                new LedgerEntry(
                                        id, Currency.GOLD, 0, LedgerReason.ADMIN_TAKE, null, -21))
                        .isOk());
        assertEquals(10, balance(id));
        assertEquals("99", value("SELECT gold_cents FROM player_season WHERE uuid=?", id));
        assertTrue(
                LEDGER.post(
                                db,
                                new LedgerEntry(
                                        id, Currency.GOLD, -10, LedgerReason.ADMIN_TAKE, null))
                        .isOk());
        assertTrue(
                LEDGER.postSet(
                                db,
                                id,
                                Currency.GOLD,
                                0,
                                LedgerReason.ADMIN_GRANT,
                                LedgerReason.ADMIN_TAKE,
                                null)
                        .isOk());
        assertEquals("0", value("SELECT gold_cents FROM player_season WHERE uuid=?", id));
        var store = new SeasonBalanceStore(new SeasonId(1));
        assertTrue(
                wiki.creeper.harbor.common.ledger.LedgerAuditor.audit(db, Currency.GOLD, store)
                        .isEmpty());
        update("UPDATE player_season SET gold_cents=1 WHERE uuid=?", id);
        assertTrue(
                wiki.creeper.harbor.common.ledger.LedgerAuditor.audit(db, Currency.GOLD, store)
                        .stream()
                        .anyMatch(row -> row.player().equals(id)));
        update("UPDATE player_season SET gold_cents=0 WHERE uuid=?", id);
    }

    @Test
    void concurrentSales() throws Exception {
        UUID id = player(1);
        try (var executor = Executors.newFixedThreadPool(6)) {
            List<Future<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                String ref = "sale-" + i;
                tasks.add(
                        executor.submit(
                                () ->
                                        LEDGER.post(
                                                        db,
                                                        new LedgerEntry(
                                                                id,
                                                                Currency.GOLD,
                                                                0,
                                                                LedgerReason.FISH_SELL,
                                                                ref,
                                                                17))
                                                .isOk()));
            }
            for (var task : tasks) assertTrue(task.get());
        }
        assertEquals(18, balance(id));
        assertEquals("0", value("SELECT gold_cents FROM player_season WHERE uuid=?", id));
    }
}
