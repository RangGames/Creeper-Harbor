package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.world.housing.FleetRights.Permission.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FleetBuildTest {
    private static FleetRights.Member crew(int rank) {
        return new FleetRights.Member("Tester", rank, 0, Map.of());
    }

    @Test
    void separatePlaceBreakAndInstant() {
        assertFalse(crew(0).mayBreak(true, false, 1));
        assertTrue(crew(1).allows(PLACE, 1));
        assertTrue(crew(1).mayBreak(true, false, 1));
        assertFalse(crew(1).mayBreak(false, false, 1));
        assertFalse(crew(2).mayBreak(true, true, 1));
        assertTrue(crew(3).mayBreak(false, false, 1));
        assertFalse(crew(3).mayBreak(false, true, 1));
        assertTrue(crew(4).mayBreak(false, true, 1));
    }

    @Test
    void independentRevocationAndExpiration() {
        var m =
                new FleetRights.Member(
                        "Tester",
                        1,
                        0,
                        Map.of(
                                INSTANT,
                                new FleetRights.Grant(true, 30),
                                BREAK,
                                new FleetRights.Grant(true, 10),
                                PLACE,
                                new FleetRights.Grant(false, Long.MAX_VALUE)));
        assertTrue(m.mayBreak(false, true, 9));
        assertFalse(m.mayBreak(false, true, 10));
        assertTrue(m.mayBreak(true, true, 29));
        assertFalse(m.mayBreak(true, true, 30));
        assertFalse(m.allows(PLACE, 31));
    }

    @Test
    void subsequentEditOfIdenticalMaterialWins() {
        UUID actor = UUID.randomUUID();
        var a =
                new BuildHistory.Edit(
                        UUID.randomUUID(),
                        actor,
                        1,
                        actor,
                        "Tester",
                        0,
                        1,
                        2,
                        3,
                        "air",
                        "stone",
                        "",
                        "");
        assertTrue(a.matches(a.stamp(), "stone"));
        assertFalse(a.matches(a.stamp(), "dirt"));
        assertFalse(a.matches(UUID.randomUUID() + "/" + actor, "stone"));
        assertFalse(a.matches(a.previous(), "stone"));
    }

    @Test
    void burstLimitAndCooldown() {
        var guard = new BuildHistory.Burst();
        for (int i = 0; i < 36; i++) assertTrue(guard.permit(100 + i));
        assertFalse(guard.permit(140));
        assertFalse(guard.permit(30139));
        assertTrue(guard.permit(30140));
        for (int i = 1; i < 100; i++) assertTrue(guard.permit(30140 + 1000 * i));
    }

    @Test
    void placeAndBreakPairCannotDebitMaterialsOrCrossActors() {
        UUID u = UUID.randomUUID();
        var a =
                new BuildHistory.Edit(
                        UUID.randomUUID(),
                        u,
                        1,
                        u,
                        "A",
                        0,
                        0,
                        0,
                        0,
                        "minecraft:air",
                        "minecraft:stone",
                        "",
                        "");
        var b =
                new BuildHistory.Edit(
                        UUID.randomUUID(),
                        u,
                        1,
                        u,
                        "A",
                        1,
                        0,
                        0,
                        0,
                        "minecraft:stone",
                        "minecraft:air",
                        a.stamp(),
                        "");
        var other =
                new BuildHistory.Edit(
                        UUID.randomUUID(),
                        u,
                        1,
                        UUID.randomUUID(),
                        "B",
                        1,
                        0,
                        0,
                        0,
                        "minecraft:stone",
                        "minecraft:air",
                        a.stamp(),
                        "");
        assertTrue(b.cancels(a));
        assertFalse(other.cancels(a));
        assertFalse(b.stamp().endsWith("/" + u));
    }

    @Test
    void onlyPaidPlacementsWithMatchingStockCanBeRefunded() {
        UUID id = UUID.randomUUID();
        String tag = "harbor:decor/oak_planks";
        for (String marker : java.util.List.of("", "!multi", tag, "paid|" + tag)) {
            var edit =
                    new BuildHistory.Edit(
                            UUID.randomUUID(),
                            id,
                            1,
                            id,
                            "Tester",
                            0,
                            0,
                            0,
                            0,
                            "minecraft:air",
                            "minecraft:oak_planks",
                            "",
                            marker);
            assertEquals(marker.equals("paid|" + tag), edit.paidFor(tag));
            assertFalse(edit.paidFor(""));
            assertFalse(edit.paidFor("harbor:decor/stone"));
        }
    }
}
