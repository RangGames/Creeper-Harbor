package wiki.creeper.harbor.npc.data;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.FlagService.Marker;
import wiki.creeper.harbor.core.api.FlagService.Scope;
import wiki.creeper.harbor.npc.api.ReputationSource;

@Testcontainers(disabledWithoutDocker = true)
class NpcProgressIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final SeasonId SEASON = new SeasonId(1);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);
    private static final ReputationSource RELEASE = ReputationSource.RELEASE;

    @Test
    void oneTimeDialogBonusAndMarkerShareTheQuitSnapshot() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var player = UUID.randomUUID();
        var npc = NpcId.parse("npc/hansol");
        var flag = "affinity_once/hansol_first_meet";
        var before = AffinityState.EMPTY.greeted(DAY).withPoints(2);
        var season = new Marker(Scope.SEASON, flag);
        var permanent = new Marker(Scope.PERM, "met_hansol");
        var after = before.claimed(Set.of(season, permanent)).withPoints(7);
        assertTrue(after.gifted(DAY).greeted(DAY.plusDays(1)).dialogClaims().contains(season));
        try (var db = new HikariDataSource(cfg)) {
            for (String module : List.of("common", "core", "npc"))
                Migrations.migrate(db, module, getClass().getClassLoader());
            try (var c = db.getConnection();
                    var marker =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM player_flags WHERE uuid = ? AND season = ? AND flag = ?")) {
                marker.setString(1, player.toString());
                marker.setInt(2, SEASON.value());
                marker.setString(3, flag);
                NpcRepository.saveAffinity(c, player, SEASON, Map.of(npc, before));
                c.setAutoCommit(false);
                NpcRepository.saveAffinity(c, player, SEASON, Map.of(npc, after));
                c.rollback();
                assertEquals(before, NpcRepository.load(c, player, SEASON, DAY, 10).affinity(npc));
                try (var rs = marker.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getInt(1));
                }
                // A repeated write after a lost acknowledgement must not award twice.
                for (int i = 0; i < 2; i++) {
                    NpcRepository.saveAffinity(c, player, SEASON, Map.of(npc, after));
                    c.commit();
                }
                var loaded = NpcRepository.load(c, player, SEASON, DAY, 10).affinity(npc);
                assertEquals(before.withPoints(7), loaded);
                assertTrue(loaded.dialogClaims().isEmpty());
                try (var rs = marker.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
                marker.setInt(2, 0);
                marker.setString(3, permanent.flag());
                try (var rs = marker.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }
        }
    }

    @Test
    void independentGiftsRejoinDayRolloverAndDuplicateOrInterruptedReputation() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var player = UUID.randomUUID();
        var bawi = NpcId.parse("npc/bawi");
        var iseul = NpcId.parse("npc/iseul");
        var gift = AffinityState.EMPTY.gifted(DAY).greeted(DAY).withPoints(12);
        try (var db = new HikariDataSource(cfg)) {
            for (String module : List.of("common", "npc"))
                Migrations.migrate(db, module, getClass().getClassLoader());
            try (var c = db.getConnection()) {
                NpcRepository.saveAffinity(
                        c,
                        player,
                        SEASON,
                        Map.of(bawi, gift, iseul, AffinityState.EMPTY.greeted(DAY)));
                NpcRepository.raiseBest(c, player, 4);
                NpcRepository.raiseBest(c, player, 2);
                long first =
                        NpcRepository.insertReputationRow(
                                c, player, SEASON, RELEASE, 10, null, DAY);
                long lost =
                        NpcRepository.insertReputationRow(c, player, SEASON, RELEASE, 7, null, DAY);
                assertTrue(lost > first && first > 0);
                NpcRepository.deleteReputation(c, player, new SeasonId(2), first);
                NpcRepository.deleteReputation(c, player, SEASON, lost);
                NpcRepository.insertReputationRow(c, player, SEASON, RELEASE, -5, "penalty", DAY);
                c.setAutoCommit(false);
                NpcRepository.saveAffinity(
                        c, player, SEASON, Map.of(bawi, gift.gifted(DAY).withPoints(100)));
                NpcRepository.insertReputationRow(
                        c, player, SEASON, RELEASE, 20, "rolled-back", DAY);
                c.rollback();
            }
            try (var pool = Executors.newFixedThreadPool(4)) {
                CountDownLatch go = new CountDownLatch(1);
                java.util.List<java.util.concurrent.Future<Long>> results =
                        new java.util.ArrayList<>();
                for (int i = 0; i < 4; i++)
                    results.add(
                            pool.submit(
                                    () -> {
                                        try (var c = db.getConnection()) {
                                            assertTrue(go.await(10, TimeUnit.SECONDS));
                                            return NpcRepository.insertReputationRow(
                                                    c, player, SEASON, RELEASE, 20, "same", DAY);
                                        }
                                    }));
                go.countDown();
                int count = 0;
                for (var result : results) if (result.get(20, TimeUnit.SECONDS) > 0) count++;
                assertEquals(1, count);
            }
            try (var c = db.getConnection()) {
                var loaded = NpcRepository.load(c, player, SEASON, DAY, 10);
                assertEquals(gift, loaded.affinity(bawi));
                assertEquals(1, loaded.affinity(bawi).giftsOn(DAY));
                assertEquals(0, loaded.affinity(iseul).giftsOn(DAY));
                assertTrue(loaded.affinity(iseul).greetedOn(DAY));
                assertEquals(30, loaded.repToday(RELEASE, DAY));
                assertEquals(3, loaded.recent().size());
                assertEquals(4, NpcRepository.loadBest(c, player));
                var next = NpcRepository.load(c, player, SEASON, DAY.plusDays(1), 10);
                assertEquals(0, next.repToday(RELEASE, DAY.plusDays(1)));
                assertEquals(0, next.affinity(bawi).giftsOn(DAY.plusDays(1)));
                assertFalse(next.affinity(bawi).greetedOn(DAY.plusDays(1)));
                assertEquals(12, next.affinity(bawi).points());
                var season2 = NpcRepository.load(c, player, new SeasonId(2), DAY, 10);
                assertEquals(0, season2.repToday(RELEASE, DAY));
                assertEquals(0, season2.affinity(bawi).points());
                assertEquals(4, NpcRepository.loadBest(c, player));
            }
        }
    }
}
