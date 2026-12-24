package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;

@Testcontainers(disabledWithoutDocker = true)
class OfflineJobsIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void savedProgressAndRewards() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var id = UUID.randomUUID();
        var ledger =
                new LedgerWriter(
                        Map.of(Currency.MULBINEUL, new SeasonBalanceStore(new SeasonId(1))));
        var curve = new LevelCurve(2, 2.05, 10, 70);
        int[] caps = {0, 30, 60, 70};
        try (var pool = new HikariDataSource(cfg)) {
            for (String module : java.util.List.of("common", "core", "jobs"))
                Migrations.migrate(pool, module, getClass().getClassLoader());
            try (var c = pool.getConnection();
                    var st = c.createStatement()) {
                c.setAutoCommit(false);
                st.execute("INSERT INTO player_season(uuid,season) VALUES('" + id + "',1)");
                for (int i = 0; i < 2; i++) {
                    OfflineJobs.progress("jobs level set user 29".split(" "), curve, caps)
                            .run(c, id, 1, ledger);
                    String result =
                            OfflineJobs.progress("jobs exp add user 999999".split(" "), curve, caps)
                                    .run(c, id, 1, ledger);
                    assertTrue(result.contains("Lv.30 EXP 0 (대기 " + curve.need(30) + ")"));
                    c.commit();
                }
                OfflineJobs.progress("jobs level reset user".split(" "), curve, caps)
                        .run(c, id, 1, ledger);
                c.rollback();
                try (var rs =
                        st.executeQuery(
                                "SELECT level,mulbineul_earned,overflow_exp FROM player_season JOIN jobs_state USING(uuid,season)")) {
                    assertTrue(rs.next());
                    assertEquals(30, rs.getInt(1));
                    assertEquals(1, rs.getInt(2));
                    assertEquals(curve.need(30), rs.getLong(3));
                }
            }
        }
    }
}
