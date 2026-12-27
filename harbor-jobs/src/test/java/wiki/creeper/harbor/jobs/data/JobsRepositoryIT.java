package wiki.creeper.harbor.jobs.data;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.jobs.api.Practice;

@Testcontainers(disabledWithoutDocker = true)
class JobsRepositoryIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void practiceFollowsOnlyCurrentLineAndPersistsAcrossWeeklySwitches() throws Exception {
        var config = new HikariConfig();
        config.setJdbcUrl(DB.getJdbcUrl());
        config.setUsername(DB.getUsername());
        config.setPassword(DB.getPassword());
        var player = UUID.randomUUID();
        var season = new SeasonId(1);
        var at = Instant.parse("2026-12-27T15:00:00Z");
        var cooldown = Duration.ofDays(7);
        try (var pool = new HikariDataSource(config)) {
            for (String module : List.of("common", "core", "jobs")) {
                Migrations.migrate(pool, module, getClass().getClassLoader());
            }
            JobLine old = JobLine.ECONOMY;
            try (var c = pool.getConnection();
                    var q =
                            c.prepareStatement(
                                    "INSERT INTO player_season(uuid,season) VALUES(?,1)")) {
                q.setString(1, player.toString());
                q.executeUpdate();
                JobsRepository.updateJob(c, player, season, old, JobTier.SECOND);
            }
            var lines = List.of(JobLine.EXPLORE, JobLine.COLLECT, JobLine.PRODUCE, JobLine.ECONOMY);
            var skills =
                    List.of(Practice.HELM, Practice.RARE_CATCH, Practice.PRODUCTION, Practice.SALE);
            var amounts = List.of(500, 3, 5, 10);
            var ceilings = List.of(10000, 50, 100, 200);
            assertTrue(Practice.ROD.available(1, Optional.empty()));
            for (var skill : skills) assertFalse(skill.available(1, Optional.of(old)));
            for (int i = 0; i < lines.size(); i++) {
                var next = lines.get(i);
                try (var c = pool.getConnection()) {
                    c.setAutoCommit(false);
                    JobsRepository.switchLine(
                            c, player, season, old, next, JobTier.SECOND, at, cooldown);
                    var stored = PracticeTotals.load(c, player, season);
                    assertEquals(i, stored.units(Practice.ROD));
                    assertEquals(
                            skills.get(i), Practice.specialty(2, Optional.of(next)).orElseThrow());
                    assertTrue(Practice.ROD.available(2, Optional.of(next)));
                    var working = stored.advance(Practice.ROD, 1, 75);
                    for (int j = 0; j < skills.size(); j++) {
                        var activity = skills.get(j);
                        boolean eligible = activity.available(2, Optional.of(next));
                        assertEquals(i == j, eligible);
                        if (eligible)
                            working = working.advance(activity, amounts.get(j), ceilings.get(j));
                        assertEquals(j <= i ? amounts.get(j) : 0, working.units(activity));
                    }
                    PracticeTotals.save(c, player, season, working);
                    PracticeTotals.save(c, player, season, stored);
                    c.commit();
                }
                old = next;
                at = at.plus(cooldown);
            }
            try (var c = pool.getConnection()) {
                var saved = PracticeTotals.load(c, player, season);
                assertEquals(4, saved.units(Practice.ROD));
                for (int j = 0; j < skills.size(); j++) {
                    var skill = skills.get(j);
                    assertEquals(amounts.get(j), saved.units(skill));
                    assertEquals(
                            ceilings.get(j),
                            saved.advance(skill, Integer.MAX_VALUE, ceilings.get(j)).units(skill));
                }
                assertEquals(
                        0, PracticeTotals.load(c, player, new SeasonId(2)).units(Practice.ROD));
            }
        }
    }

    @Test
    void paidRanksAndCooldownsSurviveStaleSavesAndReconnects() throws SQLException {
        var config = new HikariConfig();
        config.setJdbcUrl(DB.getJdbcUrl());
        config.setUsername(DB.getUsername());
        config.setPassword(DB.getPassword());
        UUID uuid = UUID.randomUUID();
        SeasonId season = new SeasonId(1);
        var skill = SkillId.parse("skill/common/casting");
        var at = Instant.parse("2027-01-10T00:00:00Z");
        try (var pool = new HikariDataSource(config)) {
            Migrations.migrate(pool, "jobs", JobsRepositoryIT.class.getClassLoader());
            try (var c = pool.getConnection()) {
                JobsRepository.setRank(c, uuid, season, skill, 1, 4);
                JobsRepository.setRank(c, uuid, season, skill, 2, 6);
                assertThrows(
                        SQLException.class,
                        () -> JobsRepository.setRank(c, uuid, season, skill, 2, 6));
                assertEquals(10L, JobsRepository.load(c, uuid, season).invested().get(skill));
                JobsRepository.useFreeReset(c, uuid, season);
                assertThrows(
                        SQLException.class, () -> JobsRepository.useFreeReset(c, uuid, season));
                var empty = PracticeTotals.load(c, uuid, season);
                assertEquals(0, empty.units(Practice.SALE));
                PracticeTotals.save(
                        c,
                        uuid,
                        season,
                        empty.advance(Practice.HELM, 200, 500).advance(Practice.SALE, 13, 50));
                PracticeTotals.save(c, uuid, season, empty.advance(Practice.HELM, 90, 500));
                JobsRepository.saveUse(c, uuid, season, JobsData.EMPTY.withCapstoneUse(at, 6, 1));
                JobsRepository.saveState(
                        c, uuid, season, JobsData.EMPTY.withOverflow(112).withTierFirst(4));
            }
            try (var c = pool.getConnection()) {
                var data = JobsRepository.load(c, uuid, season);
                assertTrue(data.freeResetUsed());
                assertTrue(data.tierFirstQ4());
                assertEquals(112, data.overflowExp());
                assertEquals(at, data.capstoneUsedAt());
                assertEquals(1, data.capstoneWeekUses());
                assertEquals(2, data.rank(skill));
                c.setAutoCommit(false);
                JobsRepository.deleteNodes(c, uuid, season, List.of(skill));
                c.rollback();
                assertEquals(2, JobsRepository.load(c, uuid, season).rank(skill));
                JobsRepository.changeLine(c, uuid, season, at.plusSeconds(1));
                JobsRepository.saveState(c, uuid, season, data);
                JobsRepository.deleteNodes(c, uuid, season, List.of(skill));
                c.commit();
                assertThrows(
                        SQLException.class,
                        () -> JobsRepository.deleteNodes(c, uuid, season, List.of(skill)));
                c.rollback();
                var changed = JobsRepository.load(c, uuid, season);
                assertEquals(0, changed.rank(skill));
                var totals = PracticeTotals.load(c, uuid, season);
                assertEquals(200, totals.units(Practice.HELM));
                assertEquals(13, totals.units(Practice.SALE));
                assertEquals(0, PracticeTotals.load(c, uuid, new SeasonId(2)).units(Practice.HELM));
                assertNull(changed.capstoneUsedAt());
                assertEquals(at.plusSeconds(1), changed.lineChangedAt());
                assertEquals(1, changed.capstoneWeekUses());
                assertEquals(JobsData.EMPTY, JobsRepository.load(c, uuid, new SeasonId(2)));
            }
        }
    }
}
