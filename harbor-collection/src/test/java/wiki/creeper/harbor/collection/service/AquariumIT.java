package wiki.creeper.harbor.collection.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.collection.data.DisplayRepository;
import wiki.creeper.harbor.collection.service.AquariumTx.Specimen;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.item.FishLedger;

@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AquariumIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final FishId A = FishId.parse("fish/dock_goby");
    private static final FishId B = FishId.parse("fish/harbor_mackerel");
    private static final Specimen GOBY = new Specimen(A, Grade.RARE, Quality.of(1), 14.1, null);
    private static final Specimen MACKEREL =
            new Specimen(B, Grade.COMMON, Quality.of(2), 26.2, null);
    private static final AquariumRules RULES =
            new AquariumRules(
                    Map.of(Grade.RARE, 5, Grade.COMMON, 1),
                    0.1,
                    3,
                    5,
                    5,
                    List.of(
                            new AquariumRules.Stage(1, 0.5, "one", List.of(), null),
                            new AquariumRules.Stage(2, 0.8, "two", List.of(), null)),
                    AquariumRules.Display.NONE);
    private HikariDataSource ds;

    @BeforeAll
    void migrate() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        ds = new HikariDataSource(cfg);
        for (String module : List.of("common", "core", "collection"))
            Migrations.migrate(ds, module, getClass().getClassLoader());
    }

    @Test
    void distinctDonorsFillOneCreditPerSpeciesAndNeverRevokeUnlocks() throws SQLException {
        var season = new SeasonId(115);
        var visible = Set.of(A, B);
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try (var insert =
                    c.prepareStatement("INSERT INTO player_season(uuid,season) VALUES (?,115)")) {
                for (UUID id : List.of(first, second)) {
                    insert.setObject(1, id);
                    insert.executeUpdate();
                }
                AquariumTx.record(c, season, first, List.of(GOBY, GOBY, GOBY), RULES, false);
                var single = AquariumProgress.load(c, season, RULES, visible, false, false, 0);
                assertEquals(0.25, single.participation().rate());
                assertEquals(1, single.state().speciesCount());
                assertEquals(0, single.state().stage());
                assertTrue(single.participation().needed(A));
                AquariumTx.record(c, season, second, List.of(GOBY), RULES, false);
                var unlocked = AquariumProgress.load(c, season, RULES, visible, false, false, 0);
                assertEquals(0.5, unlocked.participation().rate());
                assertFalse(unlocked.participation().needed(A));
                assertTrue(unlocked.raised());
                for (int i = 0; i < 5; i++) {
                    var id = UUID.randomUUID();
                    insert.setObject(1, id);
                    insert.executeUpdate();
                    AquariumTx.record(c, season, id, List.of(GOBY), RULES, false);
                }
                var capped = AquariumProgress.load(c, season, RULES, visible, false, true, 0);
                assertEquals(5, capped.participation().earned());
                assertEquals(10, capped.participation().total());
                assertEquals(0.5, capped.participation().rate());
                assertFalse(capped.raised());
                var excluded = AquariumProgress.load(c, season, RULES, Set.of(B), true, false, 0);
                assertEquals(0, excluded.participation().rate());
                assertEquals(1, excluded.state().stage());
                AquariumTx.record(c, season, first, List.of(MACKEREL), RULES, false);
                AquariumTx.record(c, season, second, List.of(MACKEREL), RULES, false);
                assertEquals(
                        0.7,
                        AquariumProgress.load(c, season, RULES, visible, false, false, 0)
                                .participation()
                                .rate());
                AquariumTx.record(c, season, UUID.randomUUID(), List.of(MACKEREL), RULES, false);
                var view = AquariumProgress.load(c, season, RULES, visible, true, false, 0);
                assertEquals(0.8, view.participation().rate());
                assertEquals(1, view.state().stage());
                assertEquals(
                        2,
                        AquariumProgress.load(c, season, RULES, visible, false, false, 0)
                                .state()
                                .stage());
                assertEquals(
                        0,
                        AquariumProgress.load(c, season, RULES, Set.of(), true, false, 0)
                                .participation()
                                .rate());
            }
            c.rollback();
        }
    }

    @AfterAll
    void close() {
        if (ds != null) ds.close();
    }

    @Test
    void concurrentBatchesApplyFirstBonusAndPersonalLimitExactlyOnce() throws Exception {
        SeasonId season = new SeasonId(1);
        UUID owner = UUID.randomUUID();
        int writers = 6;
        var ready = new CountDownLatch(writers);
        var start = new CountDownLatch(1);
        List<Future<int[]>> results = new ArrayList<>();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < writers; i++) {
                results.add(
                        workers.submit(
                                () -> {
                                    try (var c = ds.getConnection()) {
                                        c.setAutoCommit(false);
                                        // Simulate callers that already performed a consistent
                                        // read.
                                        assertTrue(
                                                CollectionRepository.species(c, season).isEmpty());
                                        ready.countDown();
                                        assertTrue(start.await(10, TimeUnit.SECONDS));
                                        int[] score =
                                                AquariumTx.record(
                                                        c,
                                                        season,
                                                        owner,
                                                        List.of(GOBY, GOBY),
                                                        RULES,
                                                        false);
                                        c.commit();
                                        return score;
                                    }
                                }));
            }
            boolean synced = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(synced);
            List<Integer> earned = new ArrayList<>();
            for (var f : results) Arrays.stream(f.get(15, TimeUnit.SECONDS)).forEach(earned::add);
            assertEquals(1, Collections.frequency(earned, 15));
            assertEquals(4, Collections.frequency(earned, 5));
            assertEquals(7, Collections.frequency(earned, 0));
        }
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertEquals(12, CollectionRepository.load(c, owner, season).donations().get(A));
            assertEquals(
                    new CollectionRepository.AquariumState(35, 1, 0),
                    CollectionRepository.aquarium(c, season));
            assertArrayEquals(
                    new int[] {5},
                    AquariumTx.record(c, season, UUID.randomUUID(), List.of(GOBY), RULES, false));
            c.commit();
        }
    }

    @Test
    void failedQuestRollsBackFishAndCanBeRetriedOnce() throws SQLException {
        var season = new SeasonId(2);
        var owner = UUID.randomUUID();
        UUID uid = UUID.randomUUID();
        var unique = new Specimen(A, Grade.RARE, Quality.of(5), 22.2, uid);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            ledger(c, season, owner, uid);
            c.commit();
            assertArrayEquals(
                    new int[] {21, 3},
                    AquariumTx.record(c, season, owner, List.of(unique, MACKEREL), RULES, false));
            c.rollback();
            assertEquals(FishLedger.State.ACTIVE, FishLedger.state(c, uid).orElseThrow());
            assertEquals(
                    CollectionRepository.AquariumState.EMPTY,
                    CollectionRepository.aquarium(c, season));
            assertTrue(CollectionRepository.species(c, season).isEmpty());
            assertThrows(
                    SQLException.class,
                    () ->
                            AquariumTx.record(
                                    c, season, owner, List.of(unique, unique), RULES, true));
            c.rollback();
            assertArrayEquals(
                    new int[] {21},
                    AquariumTx.record(c, season, owner, List.of(unique), RULES, false));
            c.commit();
            assertEquals(FishLedger.State.DONATED, FishLedger.state(c, uid).orElseThrow());
            assertThrows(
                    SQLException.class,
                    () ->
                            AquariumTx.record(
                                    c, season, owner, List.of(MACKEREL, unique), RULES, true));
            c.rollback();
            assertEquals(
                    new CollectionRepository.AquariumState(21, 1, 0),
                    CollectionRepository.aquarium(c, season));
            assertEquals(Map.of(A, 1), CollectionRepository.load(c, owner, season).donations());
        }
    }

    private static void ledger(Connection c, SeasonId season, UUID owner, UUID uid)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO fish_ledger(item_uuid,fish_id,size,quality,catcher,season) VALUES(?,?,22.2,5,?,?)")) {
            ps.setString(1, uid.toString());
            ps.setString(2, A.toString());
            ps.setString(3, owner.toString());
            ps.setInt(4, season.value());
            ps.executeUpdate();
        }
    }

    @Test
    void recountRecoversOriginalDonorAndDoesNotLowerOrRepeatStage() throws SQLException {
        var season = new SeasonId(3);
        UUID first = UUID.randomUUID();
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            AquariumTx.record(c, season, first, List.of(GOBY), RULES, false);
            AquariumTx.record(c, season, UUID.randomUUID(), List.of(GOBY), RULES, false);
            c.commit();
            try (var stmt = c.createStatement()) {
                stmt.executeUpdate("DELETE FROM aquarium_species WHERE season=3");
                stmt.executeUpdate(
                        "UPDATE aquarium_state SET points=0, species_count=0 WHERE season=3");
            }
            var recovered = AquariumProgress.load(c, season, RULES, Set.of(A, B), false, true, 0);
            assertTrue(recovered.raised());
            assertEquals(new CollectionRepository.AquariumState(20, 1, 1), recovered.state());
            assertEquals(first, recovered.species().getFirst().firstDonor());
            assertFalse(
                    AquariumProgress.load(c, season, RULES, Set.of(A, B), false, false, 0)
                            .raised());
            AquariumTx.record(c, season, first, List.of(MACKEREL), RULES, false);
            assertFalse(
                    AquariumProgress.load(c, season, RULES, Set.of(A, B), true, false, 0).raised());
            assertTrue(
                    AquariumProgress.load(c, season, RULES, Set.of(A, B), false, false, 0)
                            .raised());
            assertEquals(
                    2,
                    AquariumProgress.load(c, season, RULES, Set.of(A), false, false, 1)
                            .state()
                            .stage());
            c.commit();
        }
    }

    @Test
    void aMissingSeasonNeverInheritsPriorProgressAndForceMustBeConfigured() throws SQLException {
        var season = new SeasonId(4);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertFalse(
                    AquariumProgress.load(c, season, RULES, Set.of(), false, false, 99).raised());
            assertEquals(
                    CollectionRepository.AquariumState.EMPTY,
                    CollectionRepository.aquarium(c, season));
            assertTrue(
                    AquariumProgress.load(c, season, RULES, Set.of(A, B), false, false, 2)
                            .raised());
            assertEquals(2, CollectionRepository.aquarium(c, season).stage());
            c.commit();
        }
    }

    @Test
    void personalTankPersistsThemeAcrossFishChangeAndRemovesOnlyOneSlot() throws SQLException {
        var owner = UUID.randomUUID();
        var theme = HarborId.tryParse("harbor:theme/reef").orElseThrow();
        Instant caught = Instant.parse("2026-12-05T11:00:00Z");
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertTrue(DisplayRepository.setTheme(c, 1, 1, theme));
            assertEquals(theme, DisplayRepository.themes(c, 1).get(1));
            DisplayRepository.upsert(c, 1, owner, new DisplaySlot(1, A, 40.2, 2, caught, null));
            DisplayRepository.upsert(c, 1, owner, new DisplaySlot(2, B, 13.8, 5, caught, null));
            assertTrue(DisplayRepository.setTheme(c, 1, 1, theme));
            DisplayRepository.upsert(c, 1, owner, new DisplaySlot(1, B, 13.8, 5, caught, null));
            c.commit();
        }
        try (var c = ds.getConnection()) {
            assertEquals(
                    new DisplaySlot(1, B, 13.8, 5, caught, theme),
                    DisplayRepository.load(c, 1).getFirst());
            assertTrue(DisplayRepository.delete(c, 1, 1));
            assertFalse(DisplayRepository.delete(c, 1, 1));
            assertEquals(theme, DisplayRepository.themes(c, 1).get(1));
            DisplayRepository.setTheme(c, 1, 1, null);
            assertTrue(DisplayRepository.themes(c, 1).isEmpty());
            DisplayRepository.setTheme(c, 77, 3, theme);
            var chosen = java.util.Map.of(0, theme);
            DisplayRepository.reconcileThemes(c, 77, DisplayRepository.themes(c, 77), chosen);
            assertEquals(chosen, DisplayRepository.themes(c, 77));
            DisplayRepository.clearPlot(c, 77);
            assertTrue(DisplayRepository.themes(c, 77).isEmpty());
            assertEquals(
                    List.of(new DisplaySlot(2, B, 13.8, 5, caught, null)),
                    DisplayRepository.load(c, 1));
        }
    }

    @Test
    void fullBoxPreservesEveryHistoryRowWithoutIncreasingTheCap() throws SQLException {
        SeasonId season = new SeasonId(5);
        UUID owner = UUID.randomUUID();
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var result =
                    AquariumTx.record(
                            c, season, owner, Collections.nCopies(36 * 64, GOBY), RULES, false);
            assertEquals(35, Arrays.stream(result).sum());
            c.commit();
            assertEquals(
                    Map.of(A, 36 * 64), CollectionRepository.load(c, owner, season).donations());
            assertEquals(
                    new CollectionRepository.AquariumState(35, 1, 0),
                    CollectionRepository.aquarium(c, season));
        }
    }

    @Test
    void rareFirst() throws Exception {
        var start = new CountDownLatch(1);
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts =
                    new java.util.ArrayList<Future<wiki.creeper.harbor.core.api.Yoonseul.Found>>();
            for (var owner : ids)
                attempts.add(
                        executor.submit(
                                () -> {
                                    var item =
                                            new wiki.creeper.harbor.core.api.HarborItem.Fish(
                                                    B,
                                                    26.2,
                                                    Quality.of(2),
                                                    new wiki.creeper.harbor.common.model.PlayerRef(
                                                            owner, "angler"),
                                                    new SeasonId(1),
                                                    Instant.now(),
                                                    UUID.randomUUID(),
                                                    1,
                                                    true);
                                    try (var c = ds.getConnection()) {
                                        c.setAutoCommit(false);
                                        assertTrue(start.await(10, TimeUnit.SECONDS));
                                        var found =
                                                wiki.creeper.harbor.core.api.Yoonseul.discover(
                                                        c, item);
                                        c.commit();
                                        var repeat =
                                                wiki.creeper.harbor.core.api.Yoonseul.discover(
                                                        c, item);
                                        assertFalse(repeat.personal());
                                        assertFalse(repeat.server());
                                        assertTrue(
                                                wiki.creeper.harbor.core.api.Yoonseul.history(
                                                                c, owner)
                                                        .get(B.toString())
                                                        .personal());
                                        c.rollback();
                                        return found;
                                    }
                                }));
            start.countDown();
            var a = attempts.getFirst().get(30, TimeUnit.SECONDS);
            var b = attempts.getLast().get(30, TimeUnit.SECONDS);
            assertNotEquals(a.server(), b.server());
            assertTrue(a.personal() && b.personal());
        }
        try (var c = ds.getConnection()) {
            assertFalse(
                    wiki.creeper.harbor.core.api.Yoonseul.history(c, UUID.randomUUID())
                            .get(B.toString())
                            .personal());
        }
    }

    @Test
    void rareDisplayReturnsExactBytesOnce() throws SQLException {
        var owner = UUID.randomUUID();
        var uid = UUID.randomUUID();
        var uid2 = UUID.randomUUID();
        var slot =
                new DisplaySlot(3, A, 22.2, 5, Instant.parse("2026-12-01T00:00:00Z"), null, true);
        byte[] data = {3, 4, 5};
        try (var c = ds.getConnection();
                var q = c.createStatement()) {
            q.execute(
                    "CREATE TEMPORARY TABLE mailbox(uuid UUID,season INT,kind VARCHAR(8),item_data MEDIUMBLOB,gold BIGINT,source VARCHAR(32),ref_id VARCHAR(64),state VARCHAR(12),hold_until TIMESTAMP(3) NULL)");
            c.setAutoCommit(false);
            ledger(c, new SeasonId(1), owner, uid);
            ledger(c, new SeasonId(1), owner, uid2);
            DisplayRepository.deposit(c, 211, owner, slot, uid, data, 1);
            c.commit();
            assertThrows(
                    SQLException.class,
                    () -> DisplayRepository.deposit(c, 211, owner, slot, uid, data, 1));
            c.rollback();
            DisplayRepository.deposit(c, 211, owner, slot, uid2, new byte[] {9}, 1);
            c.rollback();
            assertEquals(List.of(slot), DisplayRepository.load(c, 211));
            assertTrue(DisplayRepository.delete(c, 211, 3));
            assertFalse(DisplayRepository.delete(c, 211, 3));
            try (var rs = q.executeQuery("SELECT item_data FROM mailbox")) {
                assertTrue(rs.next());
                assertArrayEquals(data, rs.getBytes(1));
                assertFalse(rs.next());
            }
            assertEquals(
                    wiki.creeper.harbor.core.item.FishLedger.State.ACTIVE,
                    wiki.creeper.harbor.core.item.FishLedger.state(c, uid).orElseThrow());
            c.commit();
            q.execute("DROP TEMPORARY TABLE mailbox");
        }
    }
}
