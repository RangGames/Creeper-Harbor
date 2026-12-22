package wiki.creeper.harbor.world.islet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.world.api.IsletTheme;

class IslandTest {
    private static Island island(long seed) {
        return new Island(
                2, new UUID(1, 2), "coral_isles", -240, 2000, seed, 2700000L, IsletTheme.REEF, "");
    }

    @Test
    void shapeAndSitesAreBoundedAndRepeatable() {
        var random = new Random(12);
        for (IsletTheme theme : IsletTheme.values())
            for (int i = 0; i < 128; i++) {
                long seed = random.nextLong();
                var plan = new IslandPlan(theme, seed);
                var other = new IslandPlan(theme, seed);
                assertEquals(plan.blocks, other.blocks);
                assertEquals(plan.nodes, other.nodes);
                assertEquals(8, plan.nodes.size(), () -> theme + " " + seed);
                assertTrue(plan.blocks.size() < 2000);
                assertTrue(
                        plan.blocks.keySet().stream()
                                .allMatch(
                                        p ->
                                                Math.abs(p.x()) <= 13
                                                        && Math.abs(p.z()) <= 13
                                                        && p.y() >= 0
                                                        && p.y() <= 12));
                assertTrue(plan.blocks.containsKey(new IslandPlan.Cell(0, 3, 0)));
                for (var node : plan.nodes) {
                    assertEquals(theme.node, plan.blocks.get(node));
                    assertFalse(
                            plan.blocks.containsKey(
                                    new IslandPlan.Cell(node.x(), node.y() + 1, node.z())));
                }
            }
    }

    @Test
    void restoreAllFourChunksAndSkipForeignEdits() {
        for (var theme : IsletTheme.values()) {
            Island a = island(-55156231166331192L);
            var plan = new IslandPlan(theme, a.seed());
            var copy = new HashMap<>(plan.blocks);
            for (int cx = -1; cx <= 0; cx++)
                for (int cz = -1; cz <= 0; cz++) {
                    int x = (a.x() >> 4) + cx, z = (a.z() >> 4) + cz;
                    var raw = Footprint.encode(a, plan, x, z);
                    assertTrue(raw.length() < 30000);
                    assertEquals(a.seed(), Footprint.owner(raw));
                    assertTrue(Footprint.reverse(44, raw).isEmpty());
                    for (var edit : Footprint.reverse(a.seed(), raw)) {
                        int dx = x * 16 + edit.x() - a.x(), dz = z * 16 + edit.z() - a.z();
                        assertEquals(
                                copy.remove(new IslandPlan.Cell(dx, edit.y(), dz)),
                                edit.material());
                        assertTrue(edit.owns(edit.material()));
                        assertFalse(edit.owns("DIAMOND_BLOCK"));
                        assertFalse(edit.owns(edit.original()));
                        assertEquals(edit.y() == 0 ? "WATER" : "AIR", edit.original());
                    }
                }
            assertTrue(copy.isEmpty());
        }
    }

    @Test
    void reservationSurvivesRestart() {
        var a = island(Long.MIN_VALUE);
        assertEquals(a, Island.decode(a.encode()));
        var claimed = a.found("Finder_1");
        assertEquals(claimed, Island.decode(claimed.encode()));
        assertTrue(claimed.encode().length() <= 255);
        assertEquals(45, a.minutes(0));
        assertEquals(5, a.minutes(2400000L));
        assertEquals(1, a.minutes(a.end() - 1));
        assertEquals(0, a.minutes(a.end()));
        assertTrue(a.near(-240, 2023, 23));
        assertFalse(a.near(-240, 2023.01, 23));
    }

    @Test
    void lootIsPersonalAndBoundedAcrossRollover() {
        var a = island(28);
        var b = island(29);
        var first =
                Logbook.EMPTY
                        .claim(a, 0)
                        .claim(a, Logbook.FISHED)
                        .claim(a, Logbook.DISCOVER)
                        .add("glass", 1);
        var saved = Json.GSON.fromJson(Json.GSON.toJson(first), Logbook.class);
        assertEquals(first, saved);
        assertThrows(IllegalStateException.class, () -> saved.claim(a, 0));
        assertFalse(Logbook.EMPTY.has(a, 0));
        assertFalse(saved.has(b, 0));
        var next = saved.claim(b, 1);
        assertTrue(next.has(b, 1));
        assertFalse(next.has(b, Logbook.FISHED));
        assertFalse(next.has(b, Logbook.DISCOVER));
        assertEquals(1, next.count("glass"));
        assertEquals(first.values().size(), next.values().size());
    }

    @Test
    void lunarCatchRequiresNightAndBait() {
        var moon = IsletTheme.MOON;
        assertFalse(IslandFishing.eligible(moon, 13799, true));
        assertFalse(IslandFishing.eligible(moon, 13800, false));
        assertTrue(IslandFishing.eligible(moon, 13800, true));
        assertTrue(IslandFishing.eligible(moon, 22999, true));
        assertFalse(IslandFishing.eligible(moon, 23000, true));
        assertTrue(IslandFishing.eligible(IsletTheme.PALM, 23000, false));
        assertTrue(IslandFishing.success(true, 99, 22));
        assertTrue(IslandFishing.success(false, 21, 22));
        assertFalse(IslandFishing.success(false, 22, 22));
    }

    @Test
    void notebookUsesEightDistinctSlots() {
        var slots = new HashSet<Integer>();
        assertEquals(8, Notebook.RECIPES.size());
        for (int i = 0; i < 8; i++) assertTrue(slots.add(Notebook.slot(i)));
        assertEquals(Set.of(10, 12, 14, 16, 28, 30, 32, 34), slots);
    }
}
