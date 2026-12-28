package wiki.creeper.harbor.fishing.trap;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.HarborItem;

@Testcontainers(disabledWithoutDocker = true)
class TrapRetrievalIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    private HikariDataSource migrate() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var ds = new HikariDataSource(cfg);
        Migrations.migrate(ds, "common", getClass().getClassLoader());
        Migrations.migrate(ds, "fishing", getClass().getClassLoader());
        return ds;
    }

    @Test
    void staleScanCannotRemoveAnActiveTrapAndRetryCannotDuplicateMail() throws SQLException {
        Instant t = Instant.parse("2026-12-10T06:00:00Z");
        UUID owner = UUID.randomUUID();
        try (var ds = migrate();
                Connection c = ds.getConnection()) {
            try (var st = c.createStatement()) {
                st.execute("CREATE TEMPORARY TABLE sent (n INT PRIMARY KEY) ENGINE=InnoDB");
            }
            long id =
                    TrapRepository.insert(
                            c,
                            owner,
                            1,
                            RegionId.parse("region/harbor"),
                            "harbor_main",
                            12,
                            29,
                            9,
                            TrapMath.Spec.of(Map.of()),
                            ItemId.parse("item/trap/wood"),
                            t);
            TrapCatch fish =
                    new TrapCatch("a", "fish/breakwater_rockfish", 20, 2, t.toEpochMilli());
            assertTrue(
                    TrapRepository.saveCalc(
                            c, id, t, t.plusSeconds(28800), List.of(fish), 3, 12, t));
            assertTrue(TrapRepository.stale(c, 1, t.minusMillis(1), 100).isEmpty());
            assertTrue(TrapRepository.stale(c, 2, t, 100).isEmpty());
            var stale = TrapRepository.stale(c, 1, t, 100).getFirst();
            SqlConsumer letter =
                    conn -> {
                        try (var st = conn.createStatement()) {
                            st.executeUpdate("INSERT INTO sent VALUES (1)");
                        }
                    };
            c.setAutoCommit(false);
            assertTrue(TrapRepository.take(c, id, UUID.randomUUID(), Set.of("a"), t).isEmpty());
            assertEquals(
                    1,
                    TrapRepository.take(c, id, owner, Set.of("a"), t.plusSeconds(604800)).size());
            assertTrue(
                    TrapRepository.take(c, id, owner, Set.of("a"), t.plusSeconds(604800))
                            .isEmpty());
            c.commit();
            assertFalse(TrapRepository.retrieve(c, stale, List.of(letter)));
            assertTrue(TrapRepository.stale(c, 1, t.plusSeconds(1), 100).isEmpty());
            var next = TrapRepository.stale(c, 1, t.plusSeconds(604800), 100).getFirst();
            assertTrue(TrapRepository.addBait(c, id, owner, 1, 64));
            assertFalse(TrapRepository.retrieve(c, next, List.of(letter)));
            c.commit();
            var current = TrapRepository.byId(c, id, false).orElseThrow();
            SqlConsumer failure =
                    conn -> {
                        throw new SQLException("interrupted");
                    };
            assertThrows(
                    SQLException.class,
                    () -> TrapRepository.retrieve(c, current, List.of(letter, failure)));
            c.rollback();
            assertEquals(current, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(TrapRepository.retrieve(c, current, List.of(letter)));
            c.commit();
            assertFalse(TrapRepository.retrieve(c, current, List.of(letter)));
            assertTrue(TrapRepository.byId(c, id, false).isEmpty());
            try (var st = c.createStatement();
                    var rs = st.executeQuery("SELECT COUNT(*) FROM sent")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    private static TrapPayout.Letter item(String ref) {
        return new TrapPayout.Letter(
                ref,
                c -> {
                    try (var ps = c.prepareStatement("INSERT INTO manual_mail VALUES (?)")) {
                        ps.setString(1, ref);
                        ps.executeUpdate();
                    }
                });
    }

    private static List<String> receipts(Connection c) throws SQLException {
        List<String> keys = new ArrayList<>();
        try (var statement = c.createStatement();
                var rs = statement.executeQuery("SELECT ref_id FROM manual_mail ORDER BY ref_id")) {
            while (rs.next()) keys.add(rs.getString(1));
        }
        return keys;
    }

    @Test
    void manualHarvestAndRemovalCommitOnlyForExactEntriesAndRollBackOnMailFailure()
            throws SQLException {
        var t = Instant.parse("2026-12-10T06:00:00Z");
        UUID owner = UUID.randomUUID();
        try (var ds = migrate();
                var c = ds.getConnection()) {
            try (var statement = c.createStatement()) {
                statement.execute(
                        "CREATE TEMPORARY TABLE manual_mail(ref_id VARCHAR(96) PRIMARY KEY)"
                                + " ENGINE=InnoDB");
            }
            long id =
                    TrapRepository.insert(
                            c,
                            owner,
                            72,
                            RegionId.parse("region/harbor"),
                            "harbor_main",
                            42,
                            29,
                            11,
                            TrapMath.Spec.of(Map.of()),
                            ItemId.parse("item/trap/wood"),
                            t);
            var a = new TrapCatch("a", "fish/breakwater_rockfish", 12, 2, t.toEpochMilli());
            var b = new TrapCatch("b", "fish/breakwater_rockfish", 14, 2, t.toEpochMilli());
            assertTrue(
                    TrapRepository.saveCalc(c, id, t, t.plusSeconds(3600), List.of(a, b), 3, 0, t));
            var before = TrapRepository.byId(c, id, false).orElseThrow();
            var first = item(TrapPayout.fishRef(id, a));
            var second = item(TrapPayout.fishRef(id, b));
            var broken =
                    new TrapPayout.Letter(
                            "broken",
                            _ -> {
                                throw new SQLException("mail unavailable");
                            });
            c.setAutoCommit(false);
            assertThrows(
                    SQLException.class,
                    () ->
                            TrapPayout.harvest(
                                    c, id, owner, Map.of(a, first, b, broken), t.plusSeconds(10)));
            c.rollback();
            assertEquals(before, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(receipts(c).isEmpty());
            var changed = new TrapCatch("a", a.fish(), 99, 2, a.caughtAt());
            assertThrows(
                    SQLException.class,
                    () -> TrapPayout.harvest(c, id, owner, Map.of(changed, first), t));
            c.rollback();
            assertTrue(TrapPayout.harvest(c, id, UUID.randomUUID(), Map.of(a, first), t).isEmpty());
            assertEquals(List.of(a), TrapPayout.harvest(c, id, owner, Map.of(a, first), t));
            c.commit();
            assertTrue(TrapPayout.harvest(c, id, owner, Map.of(a, first), t).isEmpty());
            assertEquals(List.of(first.ref()), receipts(c));
            assertEquals(
                    List.of(b), TrapPayout.harvest(c, id, owner, Map.of(a, first, b, second), t));
            c.commit();
            assertEquals(List.of(first.ref(), second.ref()), receipts(c));
            var row = TrapRepository.byId(c, id, false).orElseThrow();
            var trap = item(TrapPayout.boxRef(id, 0));
            var bait = item(TrapPayout.boxRef(id, 1));
            assertThrows(
                    SQLException.class, () -> TrapPayout.remove(c, row, List.of(trap, broken)));
            c.rollback();
            assertEquals(row, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(TrapRepository.addBait(c, id, owner, 1, 64));
            c.commit();
            assertThrows(SQLException.class, () -> TrapPayout.remove(c, row, List.of(trap, bait)));
            c.rollback();
            var latest = TrapRepository.byId(c, id, false).orElseThrow();
            assertEquals(4, latest.bait());
            assertEquals(List.of(first.ref(), second.ref()), receipts(c));
            assertTrue(TrapPayout.remove(c, latest, List.of(trap, bait)));
            c.commit();
            assertFalse(TrapPayout.remove(c, latest, List.of(trap, bait)));
            assertFalse(TrapRepository.retrieve(c, latest, List.of(trap.insert())));
            assertTrue(TrapRepository.byId(c, id, false).isEmpty());
            assertEquals(List.of(first.ref(), second.ref(), trap.ref(), bait.ref()), receipts(c));
        }
    }

    @Test
    void onlyCommittedManualBatchesReplayOnceEvenAfterClaimAndTrapRemoval() throws SQLException {
        var owner = UUID.randomUUID();
        var season = new SeasonId(76);
        var region = RegionId.parse("region/harbor");
        var time = Instant.parse("2026-12-27T08:00:00Z");
        var component = TrapProgress.COMPONENT;
        try (var ds = migrate();
                var c = ds.getConnection();
                var next = ds.getConnection()) {
            try (var sql = c.createStatement()) {
                sql.execute(
                        "CREATE TEMPORARY TABLE manual_mail(ref_id VARCHAR(96) PRIMARY KEY) ENGINE=InnoDB");
            }
            var id =
                    TrapRepository.insert(
                            c,
                            owner,
                            season.value(),
                            region,
                            "harbor_main",
                            4,
                            2,
                            3,
                            TrapMath.Spec.of(Map.of()),
                            ItemId.parse("item/trap/wood"),
                            time);
            var fish =
                    new HarborItem.Fish(
                            FishId.parse("fish/breakwater_rockfish"),
                            14.5,
                            Quality.of(2),
                            new PlayerRef(owner, "owner"),
                            season,
                            time,
                            UUID.randomUUID(),
                            1);
            var a = new TrapCatch("first", fish.species().toString(), 14.5, 2, time.toEpochMilli());
            var b =
                    new TrapCatch(
                            "second", fish.species().toString(), 14.5, 2, time.toEpochMilli());
            assertTrue(
                    TrapRepository.saveCalc(
                            c, id, time, time.plusSeconds(3600), List.of(a, b), 0, 0, time));
            var first = item(TrapPayout.fishRef(id, a));
            var batch = new TrapProgress.Batch(first.ref(), id, region, List.of(fish));
            c.setAutoCommit(false);
            assertEquals(List.of(a), TrapPayout.harvest(c, id, owner, Map.of(a, first), time));
            TrapProgress.stage(c, owner, season.value(), batch);
            assertThrows(
                    SQLException.class, () -> TrapProgress.stage(c, owner, season.value(), batch));
            c.rollback();
            assertTrue(receipts(c).isEmpty());
            assertEquals(TrapProgress.State.EMPTY, component.loader().load(next, owner, season));
            assertEquals(List.of(a), TrapPayout.harvest(c, id, owner, Map.of(a, first), time));
            TrapProgress.stage(c, owner, season.value(), batch);
            assertEquals(TrapProgress.State.EMPTY, component.loader().load(next, owner, season));
            c.commit();
            // Auto-retrieval uses the same mail namespace but must never generate another batch.
            var automatic = item(TrapPayout.fishRef(id, b));
            var leftover = TrapRepository.byId(c, id, false).orElseThrow();
            assertTrue(TrapRepository.retrieve(c, leftover, List.of(automatic.insert())));
            assertEquals(List.of(first.ref(), automatic.ref()), receipts(c));
            try (var sql = c.createStatement()) {
                assertEquals(2, sql.executeUpdate("DELETE FROM manual_mail"));
            }
            c.commit();
            assertEquals(
                    TrapProgress.State.EMPTY,
                    component.loader().load(next, UUID.randomUUID(), season));
            assertEquals(
                    TrapProgress.State.EMPTY,
                    component.loader().load(next, owner, new SeasonId(77)));
            var pending = component.loader().load(next, owner, season);
            assertEquals(List.of(batch), pending.pending());
            var replayed = pending.credit(batch);
            assertSame(replayed, replayed.credit(batch));
            assertTrue(replayed.pending().isEmpty());
            component.saver().save(c, owner, season, replayed);
            c.rollback();
            assertEquals(pending, component.loader().load(next, owner, season));
            component.saver().save(c, owner, season, replayed);
            c.commit();
            component.saver().save(c, owner, season, replayed);
            c.commit();
            assertEquals(TrapProgress.State.EMPTY, component.loader().load(next, owner, season));
            assertTrue(receipts(c).isEmpty());
        }
    }

    @Test
    void mergingAnOlderBatchCannotDropANewerHarvestOfTheSameTrap() {
        var owner = UUID.randomUUID();
        var item =
                new HarborItem.Fish(
                        FishId.parse("fish/breakwater_rockfish"),
                        14.5,
                        Quality.of(2),
                        new PlayerRef(owner, "owner"),
                        new SeasonId(1),
                        Instant.EPOCH,
                        UUID.randomUUID(),
                        1);
        var region = RegionId.parse("region/harbor");
        var first = new TrapProgress.Batch("trap:1:a", 1, region, List.of(item, item));
        var second = new TrapProgress.Batch("trap:1:b", 1, region, List.of(item));
        var both = new TrapProgress.State(List.of(first, second), Set.of());
        var partial = both.credit(first);
        assertEquals(List.of(second), partial.pending());
        assertSame(partial, partial.credit(first));
        assertEquals(Set.of(first.ref(), second.ref()), partial.credit(second).credited());
        assertEquals(2, both.pending().size());
        assertThrows(
                IllegalArgumentException.class,
                () -> new TrapProgress.Batch("empty", 1, region, List.of()));
    }

    @Test
    void replayRequiresTheListenersButFreshLandingStillWorksOnTheIsland() {
        assertTrue(TrapProgress.ready(ServerRole.MAIN, _ -> true, true));
        assertTrue(
                TrapProgress.ready(ServerRole.MAIN, name -> !name.equals("Harbor-World"), false));
        assertFalse(
                TrapProgress.ready(ServerRole.MAIN, name -> !name.equals("Harbor-World"), true));
        for (var role : List.of(ServerRole.INSTANCE, ServerRole.LOBBY, ServerRole.PROXY))
            assertFalse(TrapProgress.ready(role, _ -> true, true));
        for (var missing : List.of("Harbor-Quest", "Harbor-Collection", "Harbor-Jobs"))
            assertFalse(TrapProgress.ready(ServerRole.MAIN, name -> !name.equals(missing), true));
    }

    @Test
    void fallbackDoesNotSeparateProgressFromItsAcknowledgementOrBlockOtherPlayers()
            throws SQLException {
        UUID owner = UUID.randomUUID();
        String prefix = "player:" + owner + ":";
        try (var db = Database.wrap(migrate());
                var queue = new WriteBehindQueue(db, Duration.ofHours(1), 500)) {
            db.txVoid(
                    c -> {
                        try (var sql = c.createStatement()) {
                            sql.execute(
                                    "CREATE TABLE trap_progress_probe (id INT PRIMARY KEY) ENGINE=InnoDB");
                        }
                    });
            queue.stagePlayer(
                    owner,
                    () -> {
                        queue.enqueue(prefix + "collection:s", itemProbe(1));
                        queue.enqueue(prefix + "c:job_practice", itemProbe(2));
                        queue.enqueue(
                                prefix + "c:trap_progress",
                                _ -> {
                                    throw new SQLException("fixture", "23000");
                                });
                    });
            queue.enqueue("player:" + UUID.randomUUID() + ":normal", itemProbe(4));
            assertThrows(SQLException.class, () -> queue.flushNow(prefix));
            queue.flush();
            assertEquals(List.of(4), probe(db));
            assertEquals(0, queue.stats().dropped());
            queue.enqueue(prefix + "c:trap_progress", itemProbe(3));
            queue.flushNow(prefix);
            queue.flush();
            assertEquals(List.of(1, 2, 3, 4), probe(db));
            assertEquals(0, queue.stats().pending());
            db.txVoid(
                    c -> {
                        try (var sql = c.createStatement()) {
                            sql.execute("DROP TABLE trap_progress_probe");
                        }
                    });
        }
    }

    private static SqlConsumer itemProbe(int id) {
        return c -> {
            try (var insert = c.prepareStatement("INSERT INTO trap_progress_probe VALUES (?)")) {
                insert.setInt(1, id);
                insert.executeUpdate();
            }
        };
    }

    private static List<Integer> probe(Database db) throws SQLException {
        return db.tx(
                c -> {
                    var ids = new ArrayList<Integer>();
                    try (var sql = c.createStatement();
                            var rows =
                                    sql.executeQuery(
                                            "SELECT id FROM trap_progress_probe ORDER BY id")) {
                        while (rows.next()) ids.add(rows.getInt(1));
                    }
                    return ids;
                });
    }

    @Test
    void pausedCaptureLeavesOtherWritersAndFlushesFree() throws Exception {
        UUID owner = UUID.randomUUID();
        String prefix = "player:" + owner + ":";
        String other = "player:" + UUID.randomUUID() + ":";
        try (var db = Database.wrap(migrate());
                var queue = new WriteBehindQueue(db, Duration.ofHours(1), 500);
                var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            db.txVoid(
                    c -> {
                        try (var sql = c.createStatement()) {
                            sql.execute(
                                    "CREATE TABLE trap_progress_probe (id INT PRIMARY KEY) ENGINE=InnoDB");
                        }
                    });
            var entered = new CompletableFuture<Void>();
            var release = new CompletableFuture<Void>();
            var capture =
                    pool.submit(
                            () ->
                                    queue.stagePlayer(
                                            owner,
                                            () -> {
                                                queue.enqueue(
                                                        prefix + "quest:example", itemProbe(1));
                                                assertThrows(
                                                        SQLTransientException.class,
                                                        () -> queue.flushNow(prefix));
                                                entered.complete(null);
                                                release.join();
                                                queue.enqueue(
                                                        prefix + "c:trap_progress", itemProbe(2));
                                            }));
            var waiting = new CompletableFuture<Void>();
            try {
                entered.get(5, TimeUnit.SECONDS);
                var same =
                        pool.submit(
                                () -> {
                                    waiting.complete(null);
                                    queue.flushNow(prefix + "quest:example");
                                    return true;
                                });
                waiting.get(5, TimeUnit.SECONDS);
                var unaffected =
                        pool.submit(
                                () -> {
                                    queue.enqueue(other + "base", itemProbe(3));
                                    queue.flush();
                                    queue.enqueue(other + "c:inventory", itemProbe(4));
                                    queue.flushNow(other);
                                    return probe(db);
                                });
                assertEquals(List.of(3, 4), unaffected.get(3, TimeUnit.SECONDS));
                assertFalse(same.isDone());
                release.complete(null);
                capture.get(5, TimeUnit.SECONDS);
                assertTrue(same.get(5, TimeUnit.SECONDS));
                assertEquals(List.of(1, 2, 3, 4), probe(db));
                assertEquals(0, queue.stats().pending());
            } finally {
                release.complete(null);
            }

            // The first batch and its isolated retry both fail. A fresher queued snapshot wins.
            var retry = new CompletableFuture<Void>();
            var resume = new CompletableFuture<Void>();
            var writes = new AtomicInteger();
            queue.stagePlayer(
                    owner,
                    () -> {
                        queue.enqueue(prefix + "c:job_practice", itemProbe(5));
                        queue.enqueue(
                                prefix + "c:trap_progress",
                                _ -> {
                                    if (writes.incrementAndGet() == 2) {
                                        retry.complete(null);
                                        resume.join();
                                    }
                                    throw new SQLException("fixture", "23000");
                                });
                    });
            var background = pool.submit(queue::flush);
            try {
                retry.get(5, TimeUnit.SECONDS);
                queue.enqueue(prefix + "c:trap_progress", itemProbe(6));
            } finally {
                resume.complete(null);
            }
            background.get(5, TimeUnit.SECONDS);
            assertEquals(List.of(1, 2, 3, 4), probe(db));
            queue.flushNow(prefix);
            assertEquals(List.of(1, 2, 3, 4, 5, 6), probe(db));
            assertEquals(2, writes.get());
            assertEquals(0, queue.stats().pending());
            db.txVoid(
                    c -> {
                        try (var sql = c.createStatement()) {
                            sql.execute("DROP TABLE trap_progress_probe");
                        }
                    });
        }
    }
}
