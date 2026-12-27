package wiki.creeper.harbor.quest.data;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.logic.Cycles;
import wiki.creeper.harbor.quest.logic.Progress;

@Testcontainers(disabledWithoutDocker = true)
class BoardCycleIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final QuestId QUEST = QuestId.parse("quest/daily/first");
    private static final SeasonId SEASON = new SeasonId(1);
    private static final long RESET = Instant.parse("2026-12-27T15:00:00Z").toEpochMilli();
    private static final Progress BEFORE =
            Progress.start(1, "d2026-12-27", Progress.Snapshot.NONE, RESET - 1);
    private static final Progress AFTER =
            Progress.start(1, "d2026-12-28", Progress.Snapshot.NONE, RESET);

    private static HikariDataSource pool() {
        var config = new HikariConfig();
        config.setJdbcUrl(DB.getJdbcUrl());
        config.setUsername(DB.getUsername());
        config.setPassword(DB.getPassword());
        var pool = new HikariDataSource(config);
        Migrations.migrate(pool, "quest", BoardCycleIT.class.getClassLoader());
        return pool;
    }

    private static HarborTime clock(long epoch) {
        return new HarborTime(
                Clock.fixed(Instant.ofEpochMilli(epoch), HarborTime.DEFAULT_ZONE),
                LocalTime.MIDNIGHT,
                DayOfWeek.MONDAY,
                LocalDate.of(2027, 5, 3));
    }

    @Test
    void weekZeroRotatesAtMondayButAdoptsThisWeeksLegacyChoices() throws SQLException {
        UUID player = UUID.randomUUID();
        String previous = Cycles.weekly(1, 0, clock(RESET - 1));
        String now = Cycles.weekly(1, 0, clock(RESET));
        assertNotEquals(previous, now);
        assertEquals(now, Cycles.weekly(1, 0, clock(RESET + 604799999)));
        assertEquals("w1-3", Cycles.weekly(1, 3, clock(RESET)));
        assertFalse(Cycles.matches("w1-0", now, RESET - 1));
        assertTrue(Cycles.matches("w1-0", now, RESET));
        assertFalse(Cycles.matches("w2-0", now, RESET));
        assertFalse(Cycles.matches(previous, now, RESET));

        var old =
                Progress.start(1, "w1-0", Progress.Snapshot.NONE, RESET)
                        .withPaid(Progress.PAID_DONE);
        var replacement = Progress.start(1, now, Progress.Snapshot.NONE, RESET + 1);
        try (var db = pool();
                var c = db.getConnection()) {
            QuestRepository.saveBoard(
                    c,
                    player,
                    new BoardState(QuestType.WEEKLY, "w1-0", List.of(QUEST), List.of(QUEST)));
            QuestRepository.upsert(c, player, 1, QUEST, QuestState.COMPLETED, old);
            try (var ps =
                    c.prepareStatement(
                            "UPDATE quest_progress SET updated_at = FROM_UNIXTIME(?) WHERE uuid = ?")) {
                ps.setString(2, player.toString());
                ps.setLong(1, RESET / 1000);
                assertEquals(1, ps.executeUpdate());
                var loaded = QuestRepository.load(c, player, SEASON);
                assertTrue(loaded.entries().get(QUEST).current(now));
                var board = loaded.board(QuestType.WEEKLY).orElseThrow();
                assertEquals(List.of(QUEST), board.chosen());
                assertTrue(board.current("w1-0." + board.createdAt()));
                assertFalse(board.current("w1-0." + (board.createdAt() + 1)));
                assertEquals(
                        QuestRepository.AcceptResult.ALREADY,
                        QuestRepository.accept(c, player, 1, QUEST, replacement));
                ps.setLong(1, RESET / 1000 - 1);
                assertEquals(1, ps.executeUpdate());
                assertEquals(
                        QuestRepository.AcceptResult.OK,
                        QuestRepository.accept(c, player, 1, QUEST, replacement));
            }
            var open = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
            assertTrue(QuestRepository.expire(c, player, open));
            var reaccepted = Progress.start(1, now, Progress.Snapshot.NONE, RESET + 2);
            assertEquals(
                    QuestRepository.AcceptResult.OK,
                    QuestRepository.accept(c, player, 1, QUEST, reaccepted));
            assertFalse(QuestRepository.expire(c, player, open));
            assertFalse(QuestRepository.complete(c, player, 1, QUEST, replacement));
            assertTrue(QuestRepository.complete(c, player, 1, QUEST, reaccepted));
        }
    }

    @Test
    void pendingDailySurvivesResetRetryAndReconnectUntilSettled() throws SQLException {
        UUID player = UUID.randomUUID();
        var reserved =
                Progress.start(
                                1,
                                BEFORE.cycle(),
                                new Progress.Snapshot(500, 2, 3, 10, "region/harbor"),
                                RESET - 1)
                        .withMailed(0, 4)
                        .withPaid(Progress.PAID_GRANT);
        try (var db = pool()) {
            try (var c = db.getConnection()) {
                QuestRepository.upsert(c, player, 1, QUEST, QuestState.READY, reserved);
                assertTrue(QuestRepository.complete(c, player, 1, QUEST, reserved));
                assertEquals(
                        QuestRepository.AcceptResult.ALREADY,
                        QuestRepository.accept(c, player, 1, QUEST, BEFORE));
                for (int attempt = 0; attempt < 2; attempt++) {
                    assertEquals(
                            QuestRepository.AcceptResult.PENDING_REWARD,
                            QuestRepository.accept(c, player, 1, QUEST, AFTER));
                }
                var row = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
                assertEquals(QuestState.COMPLETED, row.state());
                assertEquals(reserved, row.progress());
                assertTrue(QuestRepository.savePaid(c, player, row, reserved.releaseGrant()));
            }
            try (var c = db.getConnection()) {
                var pending = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
                assertEquals(reserved.releaseGrant(), pending.progress());
                assertEquals(
                        QuestRepository.AcceptResult.PENDING_REWARD,
                        QuestRepository.accept(c, player, 1, QUEST, AFTER));
                assertTrue(QuestRepository.savePaid(c, player, pending, reserved));
                var paid = reserved.withPaid(Progress.PAID_DONE);
                assertTrue(
                        QuestRepository.savePaid(c, player, pending.withProgress(reserved), paid));
                assertEquals(
                        QuestRepository.AcceptResult.OK,
                        QuestRepository.accept(c, player, 1, QUEST, AFTER));
                assertFalse(QuestRepository.savePaid(c, player, pending, reserved));
                assertEquals(
                        AFTER,
                        QuestRepository.load(c, player, SEASON).entries().get(QUEST).progress());
            }
        }
    }

    @Test
    void legacyWeekZeroPayoutKeepsOriginalCompletionWeek() throws SQLException {
        UUID player = UUID.randomUUID();
        var old = Progress.start(1, "w1-0", Progress.Snapshot.NONE, RESET - 1);
        var next =
                Progress.start(1, Cycles.weekly(1, 0, clock(RESET)), Progress.Snapshot.NONE, RESET);
        try (var db = pool();
                var c = db.getConnection()) {
            QuestRepository.upsert(c, player, 1, QUEST, QuestState.COMPLETED, old);
            try (var ps =
                    c.prepareStatement(
                            "UPDATE quest_progress SET updated_at = FROM_UNIXTIME(?) WHERE uuid"
                                    + " = ?")) {
                ps.setLong(1, RESET / 1000 - 1);
                ps.setString(2, player.toString());
                assertEquals(1, ps.executeUpdate());
            }
            assertEquals(
                    QuestRepository.AcceptResult.PENDING_REWARD,
                    QuestRepository.accept(c, player, 1, QUEST, next));
            var pending = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
            assertTrue(
                    QuestRepository.savePaid(c, player, pending, old.withPaid(Progress.PAID_DONE)));
            var paid = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
            assertEquals(pending.updatedAt(), paid.updatedAt());
            assertFalse(paid.current(next.cycle()));
            assertEquals(
                    QuestRepository.AcceptResult.OK,
                    QuestRepository.accept(c, player, 1, QUEST, next));
        }
    }

    @Test
    void staleSaveAndReportCannotOverwriteNewDaily() throws SQLException {
        UUID player = UUID.randomUUID();
        try (var db = pool()) {
            try (var c = db.getConnection()) {
                assertEquals(
                        QuestRepository.AcceptResult.OK,
                        QuestRepository.accept(c, player, 1, QUEST, BEFORE));
                assertTrue(
                        QuestRepository.complete(
                                c, player, 1, QUEST, BEFORE.withPaid(Progress.PAID_DONE)));
                assertFalse(QuestRepository.complete(c, player, 1, QUEST, BEFORE));
                assertEquals(
                        QuestRepository.AcceptResult.ALREADY,
                        QuestRepository.accept(c, player, 1, QUEST, BEFORE));
                assertEquals(
                        QuestRepository.AcceptResult.OK,
                        QuestRepository.accept(c, player, 1, QUEST, AFTER));
                QuestRepository.saveProgress(c, player, 1, QUEST, QuestState.READY, BEFORE);
            }
            try (var c = db.getConnection()) {
                var entry = QuestRepository.load(c, player, SEASON).entries().get(QUEST);
                assertEquals(AFTER, entry.progress());
                assertEquals(QuestState.ACTIVE, entry.state());
                assertFalse(QuestRepository.complete(c, player, 1, QUEST, BEFORE));
                assertTrue(QuestRepository.complete(c, player, 1, QUEST, AFTER));
                assertFalse(
                        QuestRepository.savePaid(
                                c,
                                player,
                                new QuestEntry(QUEST, 1, QuestState.COMPLETED, BEFORE),
                                BEFORE.withPaid("stale")));
                assertEquals(
                        AFTER,
                        QuestRepository.load(c, player, SEASON).entries().get(QUEST).progress());
            }
        }
    }
}
