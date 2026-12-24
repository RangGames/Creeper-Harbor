package wiki.creeper.harbor.core.admin;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class AdminDeliveryIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void conditionalClaimAndSeasonIsolation() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var id = UUID.randomUUID();
        try (var pool = new HikariDataSource(cfg)) {
            for (String module : java.util.List.of("common", "core", "jobs"))
                Migrations.migrate(pool, module, getClass().getClassLoader());
            try (var c = pool.getConnection();
                    var st = c.createStatement()) {
                st.execute("INSERT INTO players(uuid,name) VALUES('" + id + "','TestUser')");
                assertEquals(id, AdminDelivery.find(c, "TestUser").uuid());
                assertNull(AdminDelivery.find(c, "NeverJoined"));
                var row =
                        new AdminDelivery(
                                0,
                                id,
                                "CONSOLE",
                                "play",
                                "harbor admin jobs info <target>",
                                "jobs info user");
                row.enqueue(c, 1);
                row.enqueue(c, 1);
                assertTrue(AdminDelivery.pending(c, 2, java.util.List.of(id)).isEmpty());
                var rows = AdminDelivery.pending(c, 1, java.util.List.of(id));
                assertEquals(1, rows.size());
                new AdminDelivery(
                                0,
                                id,
                                "CONSOLE",
                                "play",
                                "harbor admin player <target>",
                                "player user")
                        .enqueue(c, 1);
                assertEquals(2, AdminDelivery.pending(c, 1, java.util.List.of(id)).size());
                var first = rows.getFirst();
                assertTrue(first.transition(c, "pending", "claimed"));
                assertFalse(first.transition(c, "pending", "claimed"));
                assertTrue(first.transition(c, "claimed", "dispatched"));
                assertTrue(
                        AdminDelivery.pending(c, 1, java.util.List.of(id)).getFirst().id()
                                > first.id());
            }
        }
    }
}
