package wiki.creeper.harbor.fishing.trap;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;

@Testcontainers(disabledWithoutDocker = true)
class TrapRetrievalIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    private HikariDataSource migrate() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var ds = new HikariDataSource(cfg);
        Migrations.migrate(ds, "common", getClass().getClassLoader());
        Migrations.migrate(ds, "fishing", getClass().getClassLoader());
        return ds;
    }

    @Test
    void staleScanCannotRemoveAnActiveTrapAndRetryCannotDuplicateMail() throws SQLException {
        Instant t = Instant.parse("2026-12-10T06:00:00Z");
        UUID owner = UUID.randomUUID();
        try (var ds = migrate();
                Connection c = ds.getConnection()) {
            try (var st = c.createStatement()) {
                st.execute("CREATE TEMPORARY TABLE sent (n INT PRIMARY KEY) ENGINE=InnoDB");
            }
            long id =
                    TrapRepository.insert(
                            c,
                            owner,
                            1,
                            RegionId.parse("region/harbor"),
                            "harbor_main",
                            12,
                            29,
                            9,
                            TrapMath.Spec.of(Map.of()),
                            ItemId.parse("item/trap/wood"),
                            t);
            TrapCatch fish =
                    new TrapCatch("a", "fish/breakwater_rockfish", 20, 2, t.toEpochMilli());
            assertTrue(
                    TrapRepository.saveCalc(
                            c, id, t, t.plusSeconds(28800), List.of(fish), 3, 12, t));
            assertTrue(TrapRepository.stale(c, 1, t.minusMillis(1), 100).isEmpty());
            assertTrue(TrapRepository.stale(c, 2, t, 100).isEmpty());
            var stale = TrapRepository.stale(c, 1, t, 100).getFirst();
            SqlConsumer letter =
                    conn -> {
                        try (var st = conn.createStatement()) {
                            st.executeUpdate("INSERT INTO sent VALUES (1)");
                        }
                    };
            c.setAutoCommit(false);
            assertTrue(TrapRepository.take(c, id, UUID.randomUUID(), Set.of("a"), t).isEmpty());
            assertEquals(
                    1,
                    TrapRepository.take(c, id, owner, Set.of("a"), t.plusSeconds(604800)).size());
            assertTrue(
                    TrapRepository.take(c, id, owner, Set.of("a"), t.plusSeconds(604800))
                            .isEmpty());
            c.commit();
            assertFalse(TrapRepository.retrieve(c, stale, List.of(letter)));
            assertTrue(TrapRepository.stale(c, 1, t.plusSeconds(1), 100).isEmpty());
            var next = TrapRepository.stale(c, 1, t.plusSeconds(604800), 100).getFirst();
            assertTrue(TrapRepository.addBait(c, id, owner, 1, 64));
            assertFalse(TrapRepository.retrieve(c, next, List.of(letter)));
            c.commit();
            var current = TrapRepository.byId(c, id, false).orElseThrow();
            SqlConsumer failure =
                    conn -> {
                        throw new SQLException("interrupted");
                    };
            assertThrows(
                    SQLException.class,
                    () -> TrapRepository.retrieve(c, current, List.of(letter, failure)));
            c.rollback();
            assertEquals(current, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(TrapRepository.retrieve(c, current, List.of(letter)));
            c.commit();
            assertFalse(TrapRepository.retrieve(c, current, List.of(letter)));
            assertTrue(TrapRepository.byId(c, id, false).isEmpty());
            try (var st = c.createStatement();
                    var rs = st.executeQuery("SELECT COUNT(*) FROM sent")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    private static TrapPayout.Letter item(String ref) {
        return new TrapPayout.Letter(
                ref,
                c -> {
                    try (var ps = c.prepareStatement("INSERT INTO manual_mail VALUES (?)")) {
                        ps.setString(1, ref);
                        ps.executeUpdate();
                    }
                });
    }

    private static List<String> receipts(Connection c) throws SQLException {
        List<String> keys = new ArrayList<>();
        try (var statement = c.createStatement();
                var rs = statement.executeQuery("SELECT ref_id FROM manual_mail ORDER BY ref_id")) {
            while (rs.next()) keys.add(rs.getString(1));
        }
        return keys;
    }

    @Test
    void manualHarvestAndRemovalCommitOnlyForExactEntriesAndRollBackOnMailFailure()
            throws SQLException {
        var t = Instant.parse("2026-12-10T06:00:00Z");
        UUID owner = UUID.randomUUID();
        try (var ds = migrate();
                var c = ds.getConnection()) {
            try (var statement = c.createStatement()) {
                statement.execute(
                        "CREATE TEMPORARY TABLE manual_mail(ref_id VARCHAR(96) PRIMARY KEY)"
                                + " ENGINE=InnoDB");
            }
            long id =
                    TrapRepository.insert(
                            c,
                            owner,
                            72,
                            RegionId.parse("region/harbor"),
                            "harbor_main",
                            42,
                            29,
                            11,
                            TrapMath.Spec.of(Map.of()),
                            ItemId.parse("item/trap/wood"),
                            t);
            var a = new TrapCatch("a", "fish/breakwater_rockfish", 12, 2, t.toEpochMilli());
            var b = new TrapCatch("b", "fish/breakwater_rockfish", 14, 2, t.toEpochMilli());
            assertTrue(
                    TrapRepository.saveCalc(c, id, t, t.plusSeconds(3600), List.of(a, b), 3, 0, t));
            var before = TrapRepository.byId(c, id, false).orElseThrow();
            var first = item(TrapPayout.fishRef(id, a));
            var second = item(TrapPayout.fishRef(id, b));
            var broken =
                    new TrapPayout.Letter(
                            "broken",
                            _ -> {
                                throw new SQLException("mail unavailable");
                            });
            c.setAutoCommit(false);
            assertThrows(
                    SQLException.class,
                    () ->
                            TrapPayout.harvest(
                                    c, id, owner, Map.of(a, first, b, broken), t.plusSeconds(10)));
            c.rollback();
            assertEquals(before, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(receipts(c).isEmpty());
            var changed = new TrapCatch("a", a.fish(), 99, 2, a.caughtAt());
            assertThrows(
                    SQLException.class,
                    () -> TrapPayout.harvest(c, id, owner, Map.of(changed, first), t));
            c.rollback();
            assertTrue(TrapPayout.harvest(c, id, UUID.randomUUID(), Map.of(a, first), t).isEmpty());
            assertEquals(List.of(a), TrapPayout.harvest(c, id, owner, Map.of(a, first), t));
            c.commit();
            assertTrue(TrapPayout.harvest(c, id, owner, Map.of(a, first), t).isEmpty());
            assertEquals(List.of(first.ref()), receipts(c));
            assertEquals(
                    List.of(b), TrapPayout.harvest(c, id, owner, Map.of(a, first, b, second), t));
            c.commit();
            assertEquals(List.of(first.ref(), second.ref()), receipts(c));
            var row = TrapRepository.byId(c, id, false).orElseThrow();
            var trap = item(TrapPayout.boxRef(id, 0));
            var bait = item(TrapPayout.boxRef(id, 1));
            assertThrows(
                    SQLException.class, () -> TrapPayout.remove(c, row, List.of(trap, broken)));
            c.rollback();
            assertEquals(row, TrapRepository.byId(c, id, false).orElseThrow());
            assertTrue(TrapRepository.addBait(c, id, owner, 1, 64));
            c.commit();
            assertThrows(SQLException.class, () -> TrapPayout.remove(c, row, List.of(trap, bait)));
            c.rollback();
            var latest = TrapRepository.byId(c, id, false).orElseThrow();
            assertEquals(4, latest.bait());
            assertEquals(List.of(first.ref(), second.ref()), receipts(c));
            assertTrue(TrapPayout.remove(c, latest, List.of(trap, bait)));
            c.commit();
            assertFalse(TrapPayout.remove(c, latest, List.of(trap, bait)));
            assertFalse(TrapRepository.retrieve(c, latest, List.of(trap.insert())));
            assertTrue(TrapRepository.byId(c, id, false).isEmpty());
            assertEquals(List.of(first.ref(), second.ref(), trap.ref(), bait.ref()), receipts(c));
        }
    }
}
