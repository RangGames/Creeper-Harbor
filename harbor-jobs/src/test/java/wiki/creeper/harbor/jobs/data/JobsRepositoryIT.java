package wiki.creeper.harbor.jobs.data;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.jobs.api.Practice;

@Testcontainers(disabledWithoutDocker = true)
class JobsRepositoryIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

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
