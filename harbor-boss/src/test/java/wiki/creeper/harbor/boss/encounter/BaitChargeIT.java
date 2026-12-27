package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;

@Testcontainers(disabledWithoutDocker = true)
class BaitChargeIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @BeforeAll
    static void schema() throws Exception {
        try (var stream =
                        Objects.requireNonNull(
                                BaitChargeIT.class.getResourceAsStream(
                                        "/db/migration/boss/V1__boss.sql"));
                var c = connection();
                var statement = c.createStatement()) {
            String migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (String table :
                    List.of("boss_encounter", "boss_reward_pending", "boss_participation")) {
                int start = migration.indexOf("CREATE TABLE " + table + " (");
                statement.executeUpdate(migration.substring(start, migration.indexOf(';', start)));
            }
            statement.executeUpdate("CREATE DATABASE archive_s1");
            statement.executeUpdate("CREATE TABLE archive_s1.boss_encounter LIKE boss_encounter");
            statement.executeUpdate(
                    "CREATE TABLE archive_s1.boss_participation LIKE boss_participation");
        }
    }

    private static Connection connection() throws SQLException {
        // The ephemeral root account can create a second schema for season archive tests.
        var c = DriverManager.getConnection(DB.getJdbcUrl(), "root", DB.getPassword());
        c.setAutoCommit(false);
        return c;
    }

    private static BaitCharge charge() {
        return new BaitCharge(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                new ItemId(HarborId.parse("harbor:item/boss/summon_flame_king_carp")));
    }

    private static void record(Connection c, BaitCharge charge, String state, boolean archived)
            throws SQLException {
        String table = archived ? "archive_s1.boss_encounter" : "boss_encounter";
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO "
                                + table
                                + " (encounter_id, boss_id, season, week, server, arena_slot,"
                                + " party_size, state, started_at, leader, summon_item, seed)"
                                + " VALUES (?, 'test', 1, 1, 'test', 0, 6, ?, NOW(), ?, ?, 0)")) {
            ps.setString(1, charge.encounter().toString());
            ps.setString(2, state);
            ps.setString(3, charge.leader().toString());
            ps.setString(4, charge.item().toString());
            ps.executeUpdate();
        }
    }

    @Test
    void chargeIdentifiesBothLeaderAndNamespacedItem() {
        var charge = charge();
        assertEquals(charge, BaitCharge.decode(charge.encode(), charge.leader()));
        assertThrows(
                IllegalArgumentException.class,
                () -> BaitCharge.decode(charge.encode(), UUID.randomUUID()));
        assertThrows(
                IllegalArgumentException.class, () -> BaitCharge.decode("bad", charge.leader()));
    }

    @Test
    void missingStartRetriesAfterRollbackAndCannotReissueDeliveredBait() throws Exception {
        var charge = charge();
        try (var c = connection()) {
            assertEquals(BaitCharge.Resolution.REFUNDED, charge.resolve(c, 1));
            c.rollback();
            assertTrue(BossRepository.undelivered(c, charge.leader()).isEmpty());
            assertEquals(BaitCharge.Resolution.REFUNDED, charge.resolve(c, 1));
            c.commit();
            var rows = BossRepository.undelivered(c, charge.leader());
            assertEquals(1, rows.size());
            assertEquals("refund", rows.getFirst().kind());
            assertEquals(
                    List.of(new PendingReward.Entry("item", charge.item().toString(), 1, null)),
                    rows.getFirst().entries());
            BossRepository.markDelivered(c, List.of(rows.getFirst().id()));
            c.commit();
            assertEquals(BaitCharge.Resolution.REFUNDED, charge.resolve(c, 1));
            c.commit();
            assertTrue(BossRepository.undelivered(c, charge.leader()).isEmpty());
            assertThrows(
                    SQLException.class,
                    () -> BaitCharge.checkUnrefunded(c, charge.encounter(), charge.leader()));
        }
    }

    @Test
    void activeEncountersAreNotRefundedAndOnlyAbortedOnesCanRefund() throws Exception {
        try (var c = connection()) {
            for (String state : List.of("RUNNING", "FAILED", "CLEARED", "ABORTED")) {
                var charge = charge();
                record(c, charge, state, false);
                BaitCharge.checkUnrefunded(c, charge.encounter(), charge.leader());
                var expected =
                        switch (state) {
                            case "RUNNING" -> BaitCharge.Resolution.RUNNING;
                            case "ABORTED" -> BaitCharge.Resolution.REFUNDED;
                            default -> BaitCharge.Resolution.SPENT;
                        };
                assertEquals(expected, charge.resolve(c, 1));
                assertEquals(expected, charge.resolve(c, 1));
                assertEquals(
                        state.equals("ABORTED") ? 1 : 0,
                        BossRepository.undelivered(c, charge.leader()).size());
                c.commit();
            }
        }
    }

    @Test
    void priorSeasonVictoryCannotBecomeAnOrphanedCharge() throws Exception {
        try (var c = connection()) {
            var victory = charge();
            record(c, victory, "CLEARED", true);
            assertEquals(BaitCharge.Resolution.SPENT, victory.resolve(c, 2));
            assertTrue(BossRepository.undelivered(c, victory.leader()).isEmpty());
            var aborted = charge();
            record(c, aborted, "ABORTED", true);
            assertEquals(BaitCharge.Resolution.REFUNDED, aborted.resolve(c, 2));
            assertEquals(BaitCharge.Resolution.REFUNDED, charge().resolve(c, 2));
            var unknown = new BaitCharge(UUID.randomUUID(), victory.leader(), 3, victory.item());
            assertThrows(SQLException.class, () -> unknown.resolve(c, 2));
            assertThrows(SQLException.class, () -> unknown.resolve(c, 4));
            assertTrue(BossRepository.undelivered(c, victory.leader()).isEmpty());
            c.commit();
        }
    }

    @Test
    void anotherPlayersChargeCannotCompensateAnEncounter() throws Exception {
        try (var c = connection()) {
            var original = charge();
            record(c, original, "ABORTED", false);
            var invalid =
                    new BaitCharge(original.encounter(), UUID.randomUUID(), 1, original.item());
            assertThrows(SQLException.class, () -> invalid.resolve(c, 1));
            assertTrue(BossRepository.undelivered(c, invalid.leader()).isEmpty());
        }
    }

    @Test
    void failedFinalStateWriteDoesNotRefundAlreadyRewardedFightOnRestart() throws Exception {
        try (var c = connection()) {
            var charge = charge();
            record(c, charge, "RUNNING", false);
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO boss_participation (encounter_id, uuid, season, role,"
                                    + " rewarded) VALUES (?, ?, 1, 'anchor', 1)")) {
                ps.setString(1, charge.encounter().toString());
                ps.setString(2, UUID.randomUUID().toString());
                ps.executeUpdate();
            }
            c.commit();
            assertEquals(BaitCharge.Resolution.SPENT, charge.resolve(c, 1));
            BossRepository.abortRunning(c, "test");
            assertTrue(BaitCharge.paid(c, charge.encounter(), 0));
            assertEquals(BaitCharge.Resolution.SPENT, charge.resolve(c, 1));
            assertTrue(BossRepository.undelivered(c, charge.leader()).isEmpty());
            c.commit();
        }
    }

    @Test
    void simultaneousSessionsCanOnlyReserveOneRefund() throws Exception {
        var charge = charge();
        try (var first = connection();
                var next = connection();
                var workers = Executors.newSingleThreadExecutor()) {
            assertEquals(BaitCharge.Resolution.REFUNDED, charge.resolve(first, 1));
            var second = workers.submit(() -> charge.resolve(next, 1));
            try {
                assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            } finally {
                first.commit();
            }
            assertEquals(BaitCharge.Resolution.REFUNDED, second.get(5, TimeUnit.SECONDS));
            next.commit();
            assertEquals(1, BossRepository.undelivered(first, charge.leader()).size());
        }
    }
}
