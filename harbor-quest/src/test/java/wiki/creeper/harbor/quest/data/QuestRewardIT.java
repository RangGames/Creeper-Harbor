package wiki.creeper.harbor.quest.data;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.RefIds;

/** Exercises the real quest and mailbox constraints with separate report/recovery connections. */
@Testcontainers(disabledWithoutDocker = true)
class QuestRewardIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final QuestId QUEST = QuestId.parse("quest/main/ch4_fire_ship_rumor");
    private static final Progress START =
            Progress.start(4, "once", new Progress.Snapshot(1000, 0, 0, 600, null), 123);
    private static final Progress READY = START.withCounts(Map.of("bawi", 1), 1);
    private static final Progress CLAIM =
            READY.withPaid(Progress.PAID_GRANT).withMailed(0, 1).withMailed(1, 1);
    private final UUID id = UUID.randomUUID();

    private static Connection open() throws SQLException {
        return DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
    }

    @BeforeAll
    static void init() throws Exception {
        try (var con = open();
                var sql = con.createStatement()) {
            for (var file :
                    List.of(
                            "quest/V1__quest",
                            "economy/V1__economy",
                            "economy/V2__auction_craft_fraud")) {
                String module = file.substring(0, file.indexOf('/'));
                String ddl =
                        Files.readString(
                                Path.of(
                                        "../harbor-"
                                                + module
                                                + "/src/main/resources/db/migration/"
                                                + file
                                                + ".sql"));
                for (String part : ddl.replaceAll("(?m)^--.*$", "").split(";", -1)) {
                    String line = part.strip();
                    if (line.startsWith("CREATE TABLE quest_")
                            || line.startsWith("CREATE TABLE mailbox ")
                            || line.startsWith("ALTER TABLE mailbox")) sql.execute(line);
                }
            }
        }
    }

    private void letter(Connection c, int line) throws SQLException {
        try (var s =
                c.prepareStatement(
                        "INSERT INTO mailbox(uuid,season,kind,source,ref_id) VALUES(?,1,'item','quest',?) ON DUPLICATE KEY UPDATE id=id")) {
            s.setString(1, id.toString());
            s.setString(2, RefIds.mail(RefIds.reward(QUEST, 1, "once"), line, 0));
            s.executeUpdate();
        }
    }

    private int count(Connection c) throws SQLException {
        try (var q = c.prepareStatement("SELECT COUNT(*) FROM mailbox WHERE uuid=?")) {
            q.setString(1, id.toString());
            try (var r = q.executeQuery()) {
                assertTrue(r.next());
                return r.getInt(1);
            }
        }
    }

    private QuestEntry load(Connection c) throws SQLException {
        // Main quests also load in the next season.
        return QuestRepository.load(c, id, new SeasonId(2)).entry(QUEST).orElseThrow();
    }

    @Test
    void aFailedSceneCheckpointRetriesTheLastObjectivesWithoutFlushingAnotherPlayer()
            throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        cfg.setMaximumPoolSize(2);
        var quest = QuestId.parse("quest/main/ch5_ice_egg");
        var before = START.withCounts(Map.of("aurora", 1), 1);
        var entered = START.withCounts(Map.of("aurora", 1, "cave", 1), 2);
        String key = "player:" + id + ":quest:" + quest;
        var reject = new java.util.concurrent.atomic.AtomicBoolean(true);
        var other = new java.util.concurrent.atomic.AtomicBoolean();
        try (var c = open();
                var db = Database.wrap(new HikariDataSource(cfg));
                var queue = new WriteBehindQueue(db, java.time.Duration.ofHours(1), 100)) {
            QuestRepository.upsert(c, id, 1, quest, QuestState.ACTIVE, before);
            queue.enqueue(
                    "player:" + UUID.randomUUID() + ":quest:" + quest, conn -> other.set(true));
            queue.enqueue(
                    key,
                    conn -> {
                        QuestRepository.saveProgress(
                                conn, id, 1, quest, QuestState.ACTIVE, entered);
                        if (reject.getAndSet(false))
                            throw new SQLException("test checkpoint rollback");
                    });
            assertThrows(SQLException.class, () -> queue.flushNow(key));
            assertEquals(
                    before,
                    QuestRepository.load(c, id, new SeasonId(2))
                            .entry(quest)
                            .orElseThrow()
                            .progress());
            assertEquals(2, queue.pendingCount());
            queue.flushNow(key);
            assertEquals(
                    entered,
                    QuestRepository.load(c, id, new SeasonId(2))
                            .entry(quest)
                            .orElseThrow()
                            .progress());
            assertEquals(1, queue.pendingCount());
            assertFalse(other.get());
        }
    }

    @Test
    void exactlyOneConcurrentTurnInAndLateReadyCannotUndoIt() throws Exception {
        try (var c = open()) {
            QuestRepository.upsert(c, id, 1, QUEST, QuestState.ACTIVE, START);
            Callable<Boolean> report =
                    () -> {
                        try (var other = open()) {
                            other.setAutoCommit(false);
                            boolean won = QuestRepository.complete(other, id, 1, QUEST, CLAIM);
                            if (won) {
                                letter(other, 0);
                                letter(other, 1);
                            }
                            other.commit();
                            return won;
                        }
                    };
            long wins = 0;
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (var result :
                        pool.invokeAll(IntStream.range(0, 8).mapToObj(i -> report).toList())) {
                    if (result.get()) wins++;
                }
            }
            assertEquals(1, wins);
            var completed = load(c);
            assertTrue(completed.updatedAt() > CLAIM.acceptedAt());
            assertEquals(
                    new QuestEntry(QUEST, 1, QuestState.COMPLETED, CLAIM, completed.updatedAt()),
                    completed);
            QuestRepository.saveProgress(c, id, 1, QUEST, QuestState.READY, READY);
            assertEquals(completed, load(c));
            letter(c, 0);
            letter(c, 1);
            assertEquals(2, count(c));
        }
    }

    @Test
    void concurrentRecoveryOnlyClaimsTheOutstandingPartAndCannotUndoDone() throws Exception {
        var pending = CLAIM.releaseGrant();
        try (var c = open()) {
            QuestRepository.upsert(c, id, 1, QUEST, QuestState.COMPLETED, pending);
            letter(c, 0);
            letter(c, 1);
            var prior = load(c);
            Callable<Boolean> attempt =
                    () -> {
                        try (var other = open()) {
                            other.setAutoCommit(false);
                            boolean won = QuestRepository.savePaid(other, id, prior, CLAIM);
                            other.commit();
                            return won;
                        }
                    };
            int wins = 0;
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (var result :
                        pool.invokeAll(IntStream.range(0, 8).mapToObj(i -> attempt).toList())) {
                    if (result.get()) wins++;
                }
            }
            assertEquals(1, wins);
            c.setAutoCommit(false);
            var reserved = load(c);
            assertEquals(CLAIM, reserved.progress());
            var done = CLAIM.withPaid(Progress.PAID_DONE);
            assertTrue(QuestRepository.savePaid(c, id, reserved, done));
            c.commit();
            assertFalse(QuestRepository.savePaid(c, id, reserved, pending));
            assertEquals(done, load(c).progress());
            assertEquals(2, count(c));
            c.rollback();
        }
    }

    @Test
    void failedSecondLetterRollsBackBothCompletionAndFirstLetter() throws Exception {
        try (var c = open()) {
            QuestRepository.upsert(c, id, 1, QUEST, QuestState.ACTIVE, START);
            var beforeFailure = load(c);
            c.setAutoCommit(false);
            assertTrue(QuestRepository.complete(c, id, 1, QUEST, CLAIM));
            letter(c, 0);
            assertThrows(
                    SQLException.class,
                    () -> {
                        try (var s = c.createStatement()) {
                            s.executeUpdate(
                                    "INSERT INTO mailbox(uuid,season,kind,source) VALUES (NULL,1,'item','quest')");
                        }
                    });
            c.rollback();
            assertEquals(beforeFailure, load(c));
            QuestRepository.saveProgress(c, id, 1, QUEST, QuestState.READY, READY);
            c.commit();
            assertEquals(0, count(c));
            var ready = load(c);
            assertTrue(ready.updatedAt() >= beforeFailure.updatedAt());
            assertEquals(
                    new QuestEntry(QUEST, 1, QuestState.READY, READY, ready.updatedAt()), ready);
            assertTrue(QuestRepository.complete(c, id, 1, QUEST, CLAIM));
            c.commit();
        }
    }

    @Test
    void stalePayoutCannotRegressANewerClaimOrOverwriteAnotherAcceptance() throws Exception {
        try (var c = open()) {
            QuestRepository.upsert(c, id, 1, QUEST, QuestState.COMPLETED, READY);
            c.setAutoCommit(false);
            var before = load(c);
            assertTrue(QuestRepository.savePaid(c, id, before, CLAIM));
            c.commit();
            assertFalse(QuestRepository.savePaid(c, id, before, CLAIM));
            c.rollback();
            var first = load(c);
            assertTrue(QuestRepository.savePaid(c, id, first, CLAIM.releaseGrant()));
            c.commit();
            var pending = load(c);
            assertEquals(1, pending.progress().mailed(1));
            assertFalse(pending.progress().paid(Progress.PAID_GRANT));
            assertTrue(QuestRepository.savePaid(c, id, pending, CLAIM));
            var done = CLAIM.withPaid(Progress.PAID_DONE);
            assertTrue(QuestRepository.savePaid(c, id, load(c), done));
            c.commit();
            assertFalse(QuestRepository.savePaid(c, id, first, CLAIM.releaseGrant()));
            c.rollback();
            assertEquals(done, load(c).progress());
            var next = Progress.start(4, "once", START.snap(), START.acceptedAt() + 1);
            QuestRepository.upsert(c, id, 1, QUEST, QuestState.READY, next);
            QuestRepository.saveProgress(c, id, 1, QUEST, QuestState.ACTIVE, START);
            assertFalse(QuestRepository.complete(c, id, 1, QUEST, CLAIM));
            c.commit();
            assertEquals(next, load(c).progress());
        }
    }
}
