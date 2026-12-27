package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossService.StartResult;

class RaftSeaTest {
    private static final UUID LEADER = new UUID(1, 1);
    private static final UUID MATE = new UUID(2, 2);
    private static final List<UUID> SOLO = List.of(LEADER);
    private static final List<UUID> PAIR = List.of(LEADER, MATE);

    @Test
    void oneOrTwoPresentPlayersCanDepartTogether() {
        assertNull(RaftSea.checkCrew(LEADER, SOLO, SOLO, 1, 2));
        assertNull(RaftSea.checkCrew(LEADER, PAIR, PAIR, 1, 2));
    }

    @Test
    void neverTruncateAThreePlayerPartyEvenIfOneIsOnAnotherServer() {
        var team = List.of(LEADER, MATE, new UUID(3, 3));
        assertEquals(StartResult.PARTY_SIZE, RaftSea.checkCrew(LEADER, team, team, 1, 2));
        assertEquals(StartResult.PARTY_SIZE, RaftSea.checkCrew(LEADER, team, PAIR, 1, 2));
    }

    @Test
    void missingOrStaleMembershipCannotStartAFight() {
        assertEquals(StartResult.OUT_OF_RANGE, RaftSea.checkCrew(LEADER, PAIR, SOLO, 1, 2));
        assertEquals(StartResult.OUT_OF_RANGE, RaftSea.checkCrew(LEADER, SOLO, PAIR, 1, 2));
        assertEquals(StartResult.OUT_OF_RANGE, RaftSea.checkCrew(MATE, SOLO, SOLO, 1, 2));
        var duplicate = List.of(LEADER, LEADER);
        assertEquals(
                StartResult.OUT_OF_RANGE, RaftSea.checkCrew(LEADER, duplicate, duplicate, 1, 2));
    }

    @Test
    void terrainAndOrphanDecksAreNeverCoveredByANewRaft() {
        assertTrue(RaftWaters.clearAt(59, Material.WATER));
        assertTrue(RaftWaters.clearAt(62, Material.WATER));
        assertTrue(RaftWaters.clearAt(63, Material.AIR));
        assertFalse(RaftWaters.clearAt(59, Material.STONE));
        assertFalse(RaftWaters.clearAt(62, Material.AIR));
        assertFalse(RaftWaters.clearAt(63, Material.BARRIER));
        assertFalse(RaftWaters.clearAt(74, Material.GRASS_BLOCK));
    }
}
