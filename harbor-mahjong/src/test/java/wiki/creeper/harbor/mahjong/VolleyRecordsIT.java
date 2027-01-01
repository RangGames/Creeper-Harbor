package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;

@Testcontainers(disabledWithoutDocker = true)
class VolleyRecordsIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void onlyLastFiveMatchesInCourtOrderSurviveReconnect() throws Exception {
        var first =
                new VolleyRecords.PlayerInfo(UUID.randomUUID(), "First", "texture", "signature");
        var second = new VolleyRecords.PlayerInfo(UUID.randomUUID(), "Second", null, null);
        try (var c =
                        DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var st = c.createStatement()) {
            st.execute(
                    Files.readString(
                            Path.of(
                                    "src/main/resources/db/migration/mahjong/V5__volley_match.sql")));
            assertTrue(VolleyRecords.recent(c).isEmpty());
            for (int i = 0; i < 7; i++) {
                var rules = new VolleyRules(1, 0, 1, 11);
                rules.score(1, 0);
                VolleyRecords.save(
                        c, VolleyRecords.Match.finish(i, List.of(first, second), rules, 1));
            }
        }
        try (var c =
                DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            var recent = VolleyRecords.recent(c);
            assertEquals(
                    List.of(6L, 5L, 4L, 3L, 2L),
                    recent.stream().map(VolleyRecords.Match::finishedAt).toList());
            assertEquals(List.of(first, second), recent.getFirst().roster());
            assertEquals(new VolleyRecords.Score(0, 1), recent.getFirst().interrupted());
        }
    }
}
