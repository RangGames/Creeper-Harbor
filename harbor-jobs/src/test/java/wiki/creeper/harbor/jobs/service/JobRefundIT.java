package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.data.JobsRepository;

@Testcontainers(disabledWithoutDocker = true)
class JobRefundIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final SeasonId S = new SeasonId(1);
    private static final SkillId COMMON = SkillId.parse("skill/common/casting");
    private static final SkillId LINE = SkillId.parse("skill/explore/radar");
    private static final Instant AT = Instant.parse("2026-12-27T00:00:00Z");
    private static final Duration WAIT = Duration.ofDays(7);
    private static final SeasonBalanceStore STORE = new SeasonBalanceStore(S);
    private static final LedgerWriter LEDGER =
            new LedgerWriter(Map.of(Currency.GOLD, STORE, Currency.MULBINEUL, STORE));

    private static void tx(HikariDataSource pool, List<LedgerEntry> entries, SqlConsumer extra)
            throws SQLException {
        try (var c = pool.getConnection()) {
            c.setAutoCommit(false);
            try {
                LEDGER.applyAll(c, entries, extra);
                c.commit();
            } catch (RuntimeException | SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static JobsData check(
            HikariDataSource pool, UUID id, long gold, long points, int common, int line)
            throws SQLException {
        try (var c = pool.getConnection()) {
            assertEquals(gold, STORE.lockBalance(c, id, Currency.GOLD));
            assertEquals(points, STORE.lockBalance(c, id, Currency.MULBINEUL));
            var loaded = JobsRepository.load(c, id, S);
            assertEquals(common, loaded.rank(COMMON));
            assertEquals(line, loaded.rank(LINE));
            return loaded;
        }
    }

    private static LedgerEntry gold(UUID id, long amount) {
        return new LedgerEntry(
                id, Currency.GOLD, amount, LedgerReason.ADMIN_GRANT, UUID.randomUUID().toString());
    }

    private static LedgerEntry invest(UUID id, long amount) {
        return new LedgerEntry(
                id,
                Currency.MULBINEUL,
                -amount,
                LedgerReason.SKILL_INVEST,
                UUID.randomUUID().toString());
    }

    @Test
    void exactCostConcurrentSwitchAndRefundRollback() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        UUID id = UUID.randomUUID();
        try (var pool = new HikariDataSource(cfg)) {
            for (String module : List.of("common", "core", "jobs"))
                Migrations.migrate(pool, module, getClass().getClassLoader());
            tx(
                    pool,
                    List.of(
                            gold(id, 29999),
                            new LedgerEntry(
                                    id, Currency.MULBINEUL, 30, LedgerReason.ADMIN_GRANT, "s"),
                            invest(id, 17)),
                    c -> {
                        JobsRepository.updateJob(c, id, S, JobLine.EXPLORE, JobTier.SECOND);
                        JobsRepository.setRank(c, id, S, COMMON, 1, 10);
                        JobsRepository.setRank(c, id, S, LINE, 1, 3);
                        JobsRepository.setRank(c, id, S, LINE, 2, 4);
                    });
            var snapshot = check(pool, id, 29999, 13, 1, 2);
            SqlConsumer change =
                    c -> {
                        JobsRepository.switchLine(
                                c,
                                id,
                                S,
                                JobLine.EXPLORE,
                                JobLine.COLLECT,
                                JobTier.SECOND,
                                AT,
                                WAIT);
                        JobsRepository.deleteNodes(c, id, S, List.of(LINE), snapshot);
                    };
            var entries = SkillResets.lineEntries(id, 30000, snapshot.invested().get(LINE), 0.8);
            assertEquals(
                    LedgerError.INSUFFICIENT_FUNDS,
                    assertThrows(LedgerException.class, () -> tx(pool, entries, change)).error());
            check(pool, id, 29999, 13, 1, 2);
            tx(pool, List.of(gold(id, 30001)), c -> {});
            assertThrows(
                    SQLException.class,
                    () ->
                            tx(
                                    pool,
                                    entries,
                                    c -> {
                                        change.accept(c);
                                        throw new SQLException("simulated failure after deletion");
                                    }));
            assertNull(check(pool, id, 60000, 13, 1, 2).lineChangedAt());
            try (var workers = Executors.newFixedThreadPool(2)) {
                CountDownLatch go = new CountDownLatch(1);
                java.util.concurrent.Callable<Boolean> click =
                        () -> {
                            assertTrue(go.await(10, TimeUnit.SECONDS));
                            try {
                                tx(pool, SkillResets.lineEntries(id, 30000, 7, 0.8), change);
                                return true;
                            } catch (SQLException expected) {
                                return false;
                            }
                        };
                var a = workers.submit(click);
                var b = workers.submit(click);
                go.countDown();
                assertNotEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            }
            var after = check(pool, id, 30000, 18, 1, 0);
            assertEquals(AT, after.lineChangedAt());
            assertEquals(
                    Duration.ofMillis(1),
                    SkillResets.cooldownLeft(after, WAIT, AT.plus(WAIT).minusMillis(1)));
            assertThrows(
                    SQLException.class,
                    () ->
                            tx(
                                    pool,
                                    SkillResets.lineEntries(id, 30000, 0, 0.8),
                                    c ->
                                            JobsRepository.switchLine(
                                                    c,
                                                    id,
                                                    S,
                                                    JobLine.COLLECT,
                                                    JobLine.ECONOMY,
                                                    JobTier.SECOND,
                                                    AT.plus(WAIT).minusMillis(1),
                                                    WAIT)));
            assertEquals(AT, check(pool, id, 30000, 18, 1, 0).lineChangedAt());
            tx(
                    pool,
                    SkillResets.lineEntries(id, 30000, 0, 0.8),
                    c ->
                            JobsRepository.switchLine(
                                    c,
                                    id,
                                    S,
                                    JobLine.COLLECT,
                                    JobLine.ECONOMY,
                                    JobTier.SECOND,
                                    AT.plus(WAIT),
                                    WAIT));
            check(pool, id, 0, 18, 1, 0);
            tx(
                    pool,
                    SkillResets.resetEntries(id, 0, 10, LedgerReason.SKILL_RESET),
                    c -> {
                        JobsRepository.deleteNodes(c, id, S, List.of(COMMON), after);
                        JobsRepository.useFreeReset(c, id, S);
                    });
            assertTrue(check(pool, id, 0, 28, 0, 0).freeResetUsed());
            tx(
                    pool,
                    List.of(gold(id, 4999), invest(id, 4)),
                    c -> JobsRepository.setRank(c, id, S, COMMON, 1, 4));
            var current = check(pool, id, 4999, 24, 1, 0);
            var paid = SkillResets.resetEntries(id, 5000, 4, LedgerReason.SKILL_RESET);
            SqlConsumer reset = c -> JobsRepository.deleteNodes(c, id, S, List.of(COMMON), current);
            assertThrows(LedgerException.class, () -> tx(pool, paid, reset));
            tx(pool, List.of(gold(id, 1)), c -> {});
            assertThrows(
                    SQLException.class,
                    () ->
                            tx(
                                    pool,
                                    SkillResets.resetEntries(id, 0, 10, LedgerReason.SKILL_RESET),
                                    c ->
                                            JobsRepository.deleteNodes(
                                                    c, id, S, List.of(COMMON), after)));
            check(pool, id, 5000, 24, 1, 0);
            tx(pool, paid, reset);
            assertEquals(
                    LedgerError.DUPLICATE,
                    assertThrows(LedgerException.class, () -> tx(pool, paid.subList(1, 2), reset))
                            .error());
            check(pool, id, 0, 28, 0, 0);
            try (var c = pool.getConnection()) {
                assertFalse(JobsRepository.load(c, id, new SeasonId(2)).freeResetUsed());
            }
        }
    }
}
