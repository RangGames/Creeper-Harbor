package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.LocalDate;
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
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore.Tier;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;

/** Check fractional gold using the same MariaDB migrations and ledger as a live sale. */
@Testcontainers(disabledWithoutDocker = true)
class DailyPlayIT {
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
            Migrations.migrate(db.dataSource(), module, DailyPlayIT.class.getClassLoader());
        }
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    private static final LocalDate DAY = LocalDate.of(2026, 12, 29);
    private static final List<Tier> SCHEDULE =
            List.of(
                    new Tier(15, 30, "a", 10, "AQ=="),
                    new Tier(30, 50, "b", 10, "Ag=="),
                    new Tier(60, 100, "c", 10, "Aw=="),
                    new Tier(120, 150, "d", 5, "BA=="));

    private static DailyPlayStore.Receipt record(UUID id, long start, long end)
            throws SQLException {
        return db.tx(c -> DailyPlayStore.settle(c, LEDGER, id, 1, DAY, start, end, SCHEDULE));
    }

    private static long count(UUID id, String query) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps = c.prepareStatement(query)) {
                        ps.setString(1, id.toString());
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next());
                            return rs.getLong(1);
                        }
                    }
                });
    }

    @Test
    void serverMoveIdleGapAndReplays() throws Exception {
        var id = UUID.randomUUID();
        assertEquals(0, record(id, 0, 899999).claimed());
        assertEquals(1, record(id, 899999, 900000).grants().size());
        assertEquals(0, record(id, 0, 900000).grants().size());
        assertEquals(900100, record(id, 1200000, 1200100).elapsed());
        assertEquals(3, record(id, 1200100, 7500000).grants().size());
        assertEquals(15, record(id, 7500000, 7600000).claimed());
        assertEquals(330, count(id, "SELECT gold FROM player_season WHERE uuid=?"));
        assertEquals(
                4,
                count(
                        id,
                        "SELECT count(*) FROM mailbox WHERE uuid=? AND state='UNCLAIMED' AND source='daily_play'"));
        assertEquals(
                4, count(id, "SELECT count(*) FROM ledger WHERE uuid=? AND reason='DAILY_PLAY'"));
        assertEquals(
                1,
                db.tx(
                                c ->
                                        DailyPlayStore.settle(
                                                c,
                                                LEDGER,
                                                id,
                                                1,
                                                DAY.plusDays(1),
                                                86400000,
                                                87300000,
                                                SCHEDULE))
                        .grants()
                        .size());
    }

    @Test
    void parallelSameAccount() throws Exception {
        UUID id = UUID.randomUUID();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 20; i++)
                results.add(pool.submit(() -> record(id, 0, 1800000).grants().size()));
            int total = 0;
            for (var x : results) total += x.get();
            assertEquals(2, total);
        }
        assertEquals(80, count(id, "SELECT gold FROM player_season WHERE uuid=?"));
        assertEquals(2, count(id, "SELECT count(*) FROM mailbox WHERE uuid=?"));
    }

    @Test
    void rollbackAll() throws Exception {
        UUID id = UUID.randomUUID();
        assertThrows(
                SQLException.class,
                () ->
                        db.txVoid(
                                c -> {
                                    DailyPlayStore.settle(
                                            c, LEDGER, id, 1, DAY, 0, 900000, SCHEDULE);
                                    throw new SQLException("simulated");
                                }));
        for (String table : List.of("mailbox", "ledger", "daily_play"))
            assertEquals(0, count(id, "SELECT count(*) FROM " + table + " WHERE uuid=?"));
        assertEquals(1, record(id, 0, 900000).grants().size());
    }

    @Test
    void midnight() {
        var zone = java.time.ZoneId.of("Asia/Seoul");
        long midnight = DAY.atStartOfDay(zone).toInstant().toEpochMilli();
        var spans =
                DailyPlayStore.spans(
                        midnight - 1200, midnight + 2300, zone, java.time.LocalTime.MIDNIGHT);
        assertEquals(
                List.of(
                        new DailyPlayStore.Span(DAY.minusDays(1), midnight - 1200, midnight),
                        new DailyPlayStore.Span(DAY, midnight, midnight + 2300)),
                spans);
    }
}
