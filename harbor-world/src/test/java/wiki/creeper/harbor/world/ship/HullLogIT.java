package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.api.ShipState;
import wiki.creeper.harbor.world.api.UpgradePath;

@Testcontainers(disabledWithoutDocker = true)
class HullLogIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void existingShipAndCargoSurviveMigrationRecallRepairAndRefit() throws Exception {
        var root = Path.of("src/main/resources/db/migration/world");
        String sql = Files.readString(root.resolve("V1__world.sql"));
        try (var c =
                        DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var st = c.createStatement()) {
            int start = sql.indexOf("CREATE TABLE ships (");
            st.execute(sql.substring(start, sql.indexOf(';', start)));
            UUID owner = UUID.randomUUID();
            long id =
                    ShipRepository.insert(c, owner, 1, HarborId.parse("ship/harbor_trawler"), 100);
            byte[] items = {8, 3, 5};
            ShipRepository.updateCargo(c, id, owner, items);
            st.execute(Files.readString(root.resolve("V9__hull_log.sql")));
            var row = ShipRepository.load(c, owner, 1).getFirst();
            assertEquals(HullLog.EMPTY, row.log);
            var atSea = row.sailed(96, new HullLog(300, .5)).withDurability(96, ShipState.AFLOAT);
            ShipRepository.updateState(c, atSea);
            ShipRepository.updateState(c, atSea.withDurability(96, ShipState.STORED));
            var stored = ShipRepository.load(c, owner, 1).getFirst();
            var repaired = stored.withDurability(100, ShipState.STORED);
            ShipRepository.refit(c, 1, stored, repaired);
            ShipRepository.refit(
                    c, 1, repaired, repaired.withUpgrades(Map.of(UpgradePath.HULL, 1), 115));
            var result = ShipRepository.load(c, owner, 1).getFirst();
            assertArrayEquals(items, result.cargo());
            assertEquals(115, result.durability());
            assertEquals(atSea.log, result.log);
            assertEquals(ShipState.STORED, result.state());
            assertEquals(114, result.log.sail(115, 115, 4, .5).hp());
        }
    }

    @Test
    void boundedWearAndHullRoles() {
        for (double d : new double[] {0, Double.NaN, .25, 1000})
            assertEquals(HullLog.EMPTY, HullLog.EMPTY.sail(80, 100, d, 3).log());
        assertEquals(0, HullLog.cost("rowboat", false, true, 10, 0, 600, 3, 1));
        assertEquals(.5, HullLog.factor("starlight", true));
        assertEquals(1, HullLog.factor("starlight", false));
        assertEquals(.6, HullLog.factor("ocean_explorer", false));
        assertEquals(1, HullLog.cost("icebreaker", false, true, 0, 0, 600, 3, 1));
        assertEquals(2.1, HullLog.cost("harbor_trawler", false, true, 0, 3, 600, 3, 1), 1e-8);
        assertEquals(10, HullLog.EMPTY.sail(11, 100, 3, 3).hp());
        assertEquals(2, HullLog.EMPTY.sail(2, 100, 3, 3).hp());
        assertEquals(0, HullLog.EMPTY.sail(0, 100, 3, 3).hp());
        assertEquals(0, HullLog.penalty(51, 100));
        assertEquals(7, HullLog.penalty(50, 100));
        assertEquals(15, HullLog.penalty(25, 100));
        assertEquals(6, HullLog.boost(5));
        var state = new HullLog.Step(HullLog.EMPTY, 100);
        for (int i = 0; i < 200; i++)
            state =
                    state.log()
                            .sail(
                                    state.hp(),
                                    100,
                                    3,
                                    HullLog.cost("harbor_trawler", false, false, 3, 0, 600, 3, 1));
        assertEquals(600, state.log().metres());
        assertEquals(99, state.hp());
    }

    @Test
    void aWaveCanOnlyHitOrRewardOnce() {
        var turn = new HullLog.Steering();
        for (int i = 1; i <= 4; i++) {
            turn.begin();
            assertFalse(turn.hit(true, 59, 60));
            assertTrue(turn.turn(60, 60));
            assertFalse(turn.turn(61, 60));
            assertFalse(turn.hit(true, 70, 60));
            assertEquals(Math.min(6, 2 * i), turn.bonus());
        }
        turn.begin();
        assertFalse(turn.hit(false, 60, 60));
        assertTrue(turn.hit(true, 70, 60));
        assertFalse(turn.hit(true, 80, 60));
        assertTrue(turn.turn(90, 60));
        assertEquals(0, turn.bonus());
        turn.begin();
        assertTrue(turn.turn(40, 60));
        turn.reset();
        assertEquals(0, turn.bonus());
        assertFalse(turn.escaped());
    }
}
