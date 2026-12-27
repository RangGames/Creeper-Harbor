package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class MarketVolumeIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    private HikariDataSource migrate() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var ds = new HikariDataSource(cfg);
        Migrations.migrate(ds, "common", getClass().getClassLoader());
        Migrations.migrate(ds, "economy", getClass().getClassLoader());
        return ds;
    }

    @Test
    void failedSaleDoesNotCountAndCurrentBucketWaitsForTheNextHour() throws SQLException {
        String fish = "fish/breakwater_rockfish";
        Instant h = Instant.parse("2026-12-26T11:00:00Z");
        Duration day = Duration.ofHours(24);
        try (var ds = migrate();
                Connection c = ds.getConnection()) {
            c.setAutoCommit(false);
            MarketEngine.recordSales(c, h.minusSeconds(3600), Map.of(fish, 31));
            c.rollback();
            assertTrue(MarketEngine.salesWindow(c, h, day).isEmpty());
            MarketEngine.recordSales(c, h.minus(day).minusSeconds(3600), Map.of(fish, 100));
            MarketEngine.recordSales(c, h.minus(day), Map.of(fish, 31));
            MarketEngine.recordSales(c, h.minusSeconds(3600), Map.of(fish, 32));
            MarketEngine.recordSales(c, h, Map.of(fish, 33));
            c.commit();
            assertEquals(Map.of(fish, 63L), MarketEngine.salesWindow(c, h, day));
            assertEquals(Map.of(fish, 65L), MarketEngine.salesWindow(c, h.plusSeconds(3600), day));
            MarketEngine.recordSales(c, h, Map.of(fish, 2));
            assertEquals(Map.of(fish, 63L), MarketEngine.salesWindow(c, h, day));
            assertEquals(Map.of(fish, 67L), MarketEngine.salesWindow(c, h.plusSeconds(3600), day));
        }
    }
}
