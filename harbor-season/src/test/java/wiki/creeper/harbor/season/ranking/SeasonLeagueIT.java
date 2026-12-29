package wiki.creeper.harbor.season.ranking;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.DriverManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;

@Testcontainers(disabledWithoutDocker = true)
class SeasonLeagueIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void settledOnlyAndPermanentTitles() throws Exception {
        try (var c =
                        DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var st = c.createStatement()) {
            for (String sql :
                    List.of(
                            "SET @a=UUID(), @b=UUID()",
                            "CREATE TABLE sea_event_log(run_id INT,event_id VARCHAR(96),run_season INT,started_at TIMESTAMP,ends_at TIMESTAMP,state VARCHAR(12),manual BOOLEAN)",
                            "CREATE TABLE tournament_score(run_id INT,uuid UUID,name VARCHAR(32),score INT,season INT,updated_at TIMESTAMP,rewarded BOOLEAN)",
                            "CREATE TABLE titles(uuid UUID,title_id VARCHAR(96),season INT,ref_id VARCHAR(64),PRIMARY KEY(uuid,title_id))",
                            "INSERT INTO sea_event_log SELECT seq,'harbor:event/weekly_tournament',1,FROM_UNIXTIME(1800000000+seq*604800),FROM_UNIXTIME(1800000000+seq*604800+3600),IF(seq=6,'CANCELLED','ENDED'),seq=5 FROM seq_0_to_9",
                            "INSERT INTO tournament_score SELECT run_id,@a,'A',80,1,started_at,run_id<>7 FROM sea_event_log",
                            "INSERT INTO tournament_score SELECT run_id,@b,'B',80,1,ends_at,run_id<>7 FROM sea_event_log"))
                st.execute(sql);
            var start = java.time.Instant.ofEpochSecond(1800000000L + 604800);
            var end = start.plusSeconds(604800 * 7L);
            var t = SeasonLeague.load(c, 1, null, start, end);
            assertEquals(2, t.players().size());
            assertEquals(400, t.rows().getFirst().value());
            assertEquals(300, t.rows().getLast().value());
            assertTrue(SeasonLeague.load(c, 2, null, start, end).players().isEmpty());
            assertEquals(5, SeasonLeague.settle(c, 1, t.players()).size());
            assertTrue(SeasonLeague.settle(c, 1, t.players()).isEmpty());
            assertTrue(SeasonLeague.settle(c, 2, t.players()).isEmpty());
        }
    }
}
