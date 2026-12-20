package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class CookbookIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void cookAndRollbackAndDailySale() throws SQLException {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        try (var ds = new HikariDataSource(cfg)) {
            Migrations.migrate(ds, "common", getClass().getClassLoader());
            Migrations.migrate(ds, "economy", getClass().getClassLoader());
            UUID player = UUID.randomUUID();
            String recipe = "harbor:recipe/grilled_fish";
            try (var c = ds.getConnection()) {
                c.setAutoCommit(false);
                assertEquals(1, CookOrder.read(c, player).level());
                var first = new CookOrder(recipe, "chef", 1, 5, "mackerel", "food");
                assertFalse(CookOrder.read(c, player).knows(recipe));
                assertThrows(SQLException.class, () -> first.recordMeal(c, player));
                CookOrder.learn(c, player, recipe);
                assertTrue(CookOrder.read(c, player).knows(recipe));
                assertEquals(0, CookOrder.read(c, player).count());
                first.recordMeal(c, player);
                c.rollback();
                assertFalse(CookOrder.read(c, player).knows(recipe));
                CookOrder.learn(c, player, recipe);
                assertEquals(0, CookOrder.read(c, player).count());
                first.recordMeal(c, player);
                new CookOrder(recipe, "chef", 3, 2, "mackerel", "food").recordMeal(c, player);
                c.commit();
                CookOrder.learn(c, player, recipe);
                var book = CookOrder.read(c, player);
                assertTrue(book.knows(recipe));
                assertFalse(book.knows("different"));
                assertFalse(CookOrder.read(c, UUID.randomUUID()).knows(recipe));
                assertEquals(4, book.count());
                assertEquals(5, book.get(recipe).best());
                assertFalse(book.get(recipe).firstDay().isEmpty());
                assertEquals(0, CookOrder.read(c, UUID.randomUUID()).count());
                try (var st =
                        c.prepareStatement(
                                "INSERT INTO ledger(uuid,currency,delta,balance_after,reason,ref_id) VALUES(?,'GOLD',120,120,'ITEM_SELL',?)")) {
                    st.setString(1, player.toString());
                    st.setString(2, "inn:2026-12-16");
                    assertEquals(1, st.executeUpdate());
                    assertEquals(
                            1062,
                            assertThrows(SQLException.class, () -> st.executeUpdate())
                                    .getErrorCode());
                    st.setString(2, "inn:2026-12-17");
                    assertEquals(1, st.executeUpdate());
                }
                c.rollback();
            }
        }
    }
}
