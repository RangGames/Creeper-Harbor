package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.world.content.SeaEventDef;

@Testcontainers(disabledWithoutDocker = true)
class TournamentSettlementIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final Map<String, SeaEventDef.Tournament> RULES =
            Map.of(
                    "weekly",
                    new SeaEventDef.Tournament(
                            Map.of(),
                            0.25,
                            "tournament",
                            List.of(new SeaEventDef.Reward(1, 1, 5000))));

    @BeforeAll
    static void schema() throws Exception {
        try (var stream =
                        Objects.requireNonNull(
                                TournamentSettlementIT.class.getResourceAsStream(
                                        "/db/migration/world/V1__world.sql"));
                var c = connection(0);
                var statement = c.createStatement()) {
            String migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (String table : List.of("sea_event_log", "tournament_score")) {
                int start = migration.indexOf("CREATE TABLE " + table + " (");
                statement.executeUpdate(migration.substring(start, migration.indexOf(';', start)));
            }
        }
    }

    // Use a controlled MariaDB session clock, so the exact boundary needs no wall-clock sleeps.
    private static Connection connection(int secondsAfterEnd) throws SQLException {
        var c = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        c.setAutoCommit(false);
        try (var statement = c.createStatement()) {
            statement.execute("SET timestamp = " + (1_750_000_000 + secondsAfterEnd));
            statement.execute("SET innodb_lock_wait_timeout = 8");
        }
        return c;
    }

    private static void seed(Connection c, String run, int season, String state)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO sea_event_log (run_id, event_id, run_season, state, ends_at)"
                                + " VALUES (?, 'weekly', ?, ?, FROM_UNIXTIME(1750000000))")) {
            ps.setString(1, run);
            ps.setInt(2, season);
            ps.setString(3, state);
            ps.executeUpdate();
        }
        c.commit();
    }

    @Test
    void lateCatchCannotReplaceWinnerOrReopenPaidTournament() throws Exception {
        try (var early = connection(29);
                var atDeadline = connection(30);
                var late = connection(31)) {
            seed(early, "cutoff", 1, "ENDED");
            assertTrue(TournamentManager.add(early, "cutoff", A, 1, "A", 13));
            assertTrue(TournamentManager.add(early, "cutoff", A, 1, "A", 13));
            assertTrue(TournamentManager.due(early, 1, RULES).isEmpty());
            early.commit();
            assertFalse(TournamentManager.add(atDeadline, "cutoff", B, 1, "B", 100));
            var first = TournamentManager.due(atDeadline, 1, RULES).getFirst().rows().getFirst();
            atDeadline.commit();
            assertEquals(A, first.uuid());
            assertEquals(26, first.score());
            assertEquals(2, first.catches());
            assertFalse(TournamentManager.add(late, "cutoff", B, 1, "B", 100));
            assertFalse(TournamentManager.add(late, "cutoff", A, 1, "A", 13));
            assertEquals(first, TournamentManager.due(late, 1, RULES).getFirst().rows().getFirst());
            TournamentManager.markRewarded(late, "cutoff");
            late.commit();
            assertFalse(TournamentManager.add(late, "cutoff", B, 1, "B", 100));
            assertTrue(TournamentManager.due(late, 1, RULES).isEmpty());
            assertEquals(List.of(first), TournamentManager.top(late, 1, null, 5));
        }
    }

    @Test
    void payoutWaitsForAcceptedWriteOnAnotherConnectionAndRanksCommittedScore() throws Exception {
        try (var writer = connection(29);
                var scheduler = connection(30);
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            seed(writer, "race", 2, "ENDED");
            assertTrue(TournamentManager.add(writer, "race", A, 2, "A", 13));
            writer.commit();
            assertTrue(TournamentManager.add(writer, "race", B, 2, "B", 100));
            var started = new CountDownLatch(1);
            var pending =
                    executor.submit(
                            () -> {
                                started.countDown();
                                return TournamentManager.due(scheduler, 2, RULES);
                            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> pending.get(150, TimeUnit.MILLISECONDS));
            } finally {
                writer.commit();
            }
            var winner = pending.get(5, TimeUnit.SECONDS).getFirst().rows().getFirst();
            scheduler.commit();
            assertEquals(B, winner.uuid());
            assertEquals(100, winner.score());
        }
    }

    @Test
    void simultaneousPlayersCanScoreAndUnrelatedRunRemainsUnlocked() throws Exception {
        try (var first = connection(29);
                var second = connection(29);
                var scheduler = connection(30)) {
            seed(first, "busy", 5, "ACTIVE");
            seed(first, "other", 5, "ENDED");
            assertTrue(TournamentManager.add(first, "other", A, 5, "A", 13));
            first.commit();
            assertTrue(TournamentManager.add(first, "busy", A, 5, "A", 13));
            assertTrue(TournamentManager.add(second, "busy", B, 5, "B", 100));
            second.commit();
            var settled = TournamentManager.due(scheduler, 5, RULES);
            scheduler.commit();
            assertEquals(1, settled.size());
            assertEquals("other", settled.getFirst().runId());
            first.commit();
        }
    }

    @Test
    void abortedScoreCannotBeCountedAndStaleServerCannotEnterWrongRun() throws Exception {
        try (var writer = connection(10);
                var scheduler = connection(30)) {
            seed(writer, "active", 3, "ACTIVE");
            seed(writer, "aborted", 3, "CANCELLED");
            seed(writer, "warn", 3, "WARN");
            assertTrue(TournamentManager.add(writer, "active", A, 3, "A", 13));
            writer.rollback();
            assertFalse(TournamentManager.add(writer, "active", A, 4, "A", 13));
            for (String run : List.of("aborted", "warn", "missing")) {
                assertFalse(TournamentManager.add(writer, run, A, 3, "A", 13));
            }
            writer.commit();
            assertTrue(TournamentManager.top(scheduler, 3, null, 5).isEmpty());
            assertTrue(TournamentManager.due(scheduler, 3, RULES).isEmpty());
        }
    }
}
