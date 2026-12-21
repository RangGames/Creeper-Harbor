package wiki.creeper.harbor.season.ranking;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.DriverManager;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.season.ranking.HarborRanks.Kind;

@Testcontainers(disabledWithoutDocker = true)
class HarborRanksIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void seasonAndLifetime() throws Exception {
        try (var c =
                        DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var st = c.createStatement()) {
            for (String sql :
                    List.of(
                            "SET @a=UUID(), @b=UUID()",
                            "CREATE TABLE players(uuid UUID,name VARCHAR(16))",
                            "INSERT INTO players VALUES (@a,'Alice'),(@b,'Bob')",
                            "CREATE TABLE player_season(uuid UUID,season INT,level INT,exp BIGINT)",
                            "CREATE TABLE rank_level_history LIKE player_season",
                            "INSERT INTO player_season VALUES(@a,2,4,10),(@b,2,4,11)",
                            "INSERT INTO rank_level_history VALUES(@a,1,9,20)",
                            "CREATE TABLE codex_season(uuid UUID,season INT,fish_id VARCHAR(96))",
                            "INSERT INTO codex_season VALUES(@a,2,'fish/a'),(@a,2,'fish/locked')",
                            "CREATE TABLE codex_total AS SELECT * FROM codex_season",
                            "CREATE TABLE aquarium_donation(uuid UUID,season INT,points INT)",
                            "INSERT INTO aquarium_donation VALUES(@a,1,4),(@a,2,7)",
                            "CREATE TABLE ledger(uuid UUID,currency VARCHAR(16),delta BIGINT,reason VARCHAR(32),created_at DATETIME)",
                            "INSERT INTO ledger VALUES(@a,'GOLD',7,'FISH_SELL','2026-01-01'),(@a,'GOLD',8,'QUEST_REWARD','2024-01-01'),(@a,'GOLD',100,'AUCTION_SALE',NOW()),(@a,'GOLD',100,'ADMIN_GRANT',NOW()),(@a,'GOLD',100,'MAIL_GOLD',NOW()),(@a,'GOLD',-3,'ITEM_SELL',NOW())",
                            "CREATE TABLE housing_plot(plot_id INT,owner UUID)",
                            "INSERT INTO housing_plot VALUES(1,@a)",
                            "CREATE TABLE housing_like(plot_id INT,uuid UUID,day DATE)",
                            "INSERT INTO housing_like VALUES(1,@a,'2026-01-01'),(1,@b,'2026-01-01'),(1,@b,'2026-01-02')",
                            "CREATE TABLE housing_visit AS SELECT * FROM housing_like",
                            "CREATE TABLE social_profile(uuid UUID,hearts INT)",
                            "INSERT INTO social_profile VALUES(@a,6)",
                            "CREATE TABLE social_give(target UUID,kind VARCHAR(16),day DATE)",
                            "INSERT INTO social_give VALUES(@a,'heart','2026-01-01'),(@a,'praise','2026-01-01')",
                            "CREATE TABLE fishing_cleanup(uuid UUID,season INT,recovered BIGINT)",
                            "INSERT INTO fishing_cleanup VALUES(@a,2,8),(@a,1,5)")) st.execute(sql);
            for (boolean all : List.of(false, true)) {
                for (Kind k : Kind.values()) {
                    var board =
                            HarborRanks.query(
                                    c,
                                    new HarborRanks.Key(k, all, 2),
                                    ZonedDateTime.parse("2025-01-01T00:00Z"),
                                    List.of("fish/a", "fish/b"),
                                    "");
                    var row = board.rows().getFirst();
                    assertEquals(!all && k == Kind.LEVEL ? "Bob" : "Alice", row.name());
                    assertEquals(
                            switch (k) {
                                case LEVEL -> all ? 9 : 4;
                                case CODEX, VISITS -> 1;
                                case AQUARIUM -> all ? 11 : 7;
                                case INCOME -> all ? 15 : 7;
                                case LIKES -> 2;
                                case HEARTS -> all ? 6 : 1;
                                case CLEANUP -> all ? 13 : 8;
                            },
                            row.score(),
                            k.name());
                }
            }
        }
    }
}
