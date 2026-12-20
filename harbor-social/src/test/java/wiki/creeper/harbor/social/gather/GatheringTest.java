package wiki.creeper.harbor.social.gather;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GatheringTest {
    @Test
    void extraVegetablesAreIndependentOfTheNormalRoll() {
        for (var kind : GatherRules.Kind.values()) {
            for (int i = 0; i < 100; i++) {
                assertEquals(
                        kind == GatherRules.Kind.GRASS && i < 50,
                        GatherRules.extraVegetable(kind, i, 50));
                assertFalse(GatherRules.extraVegetable(kind, i, 0));
                assertFalse(GatherRules.VEGETABLES.contains(kind.roll(i, 15)));
            }
        }
        for (var name : GatherRules.VEGETABLES)
            assertEquals("item/material/" + name, GatherRules.target(name));
        assertEquals(52, GatherRules.duration(60, 8));
        assertEquals(60, GatherRules.duration(60, 0));
        assertEquals(2, GatherRules.duration(4, 8));
    }

    @Test
    void everySiteRequiresTheRakeEvenAtLowTide() {
        for (var kind : GatherRules.Kind.values()) {
            assertFalse(GatherRules.allowed(kind, false, true));
            assertFalse(GatherRules.allowed(kind, false, false));
            assertTrue(GatherRules.allowed(kind, true, true));
            assertEquals(kind != GatherRules.Kind.FLAT, GatherRules.allowed(kind, true, false));
        }
    }

    @Test
    void timerHasThirtySevenFrames() {
        int duration = GatherRules.duration(60);
        assertEquals(0, GatherRules.timerFrame(0, duration));
        assertEquals(18, GatherRules.timerFrame(30, duration));
        assertEquals(36, GatherRules.timerFrame(60, duration));
        assertTrue(GatherRules.duration(0) > 0);
    }

    @Test
    void everyHarvestRollHasAnObjectiveId() {
        Set<String> targets = new HashSet<>();
        for (var kind : GatherRules.Kind.values()) {
            for (int i = 0; i < 100; i++) targets.add(GatherRules.target(kind.roll(i, 15)));
        }
        assertEquals(
                Set.of(
                        "minecraft:potato",
                        "minecraft:brown_mushroom",
                        "item/material/clam",
                        "item/material/octopus",
                        "item/material/berry",
                        "item/material/herb",
                        "item/material/seaweed",
                        "item/material/urchin",
                        "item/material/abalone"),
                targets);
    }

    @Test
    void warningOnlyOnceBeforeOpeningIncludingRestart() {
        var r = new Random(42);
        Tide clock = new Tide(false, 1200000, false);
        assertSame(clock, clock.advance(899999, r));
        Tide warned = clock.advance(900000, r);
        assertTrue(warned.warned());
        assertFalse(warned.open());
        Tide restored = Tide.restore(warned.encode(), 910000, r);
        assertEquals(warned, restored);
        assertSame(restored, restored.advance(1199999, r));
        Tide open = restored.advance(1200000, r);
        assertTrue(open.open());
        assertFalse(open.warned());
        assertSame(open, open.advance(open.end() - 1, r));
        Tide closed = open.advance(open.end(), r);
        assertFalse(closed.open());
        assertFalse(closed.warned());
    }

    @Test
    void durationVariesIndependentlyAndIncludesBothEndpoints() {
        var r = new Random(321);
        Set<Long> low = new HashSet<>();
        Set<Long> high = new HashSet<>();
        Tide t = new Tide(true, 0, false);
        for (int i = 0; i < 1000; i++) {
            long start = t.end();
            t = t.advance(start, r);
            long duration = t.end() - start;
            assertTrue(duration >= 600000 && duration <= 1800000);
            (t.open() ? low : high).add(duration);
        }
        assertEquals(21, low.size());
        assertEquals(low, high);
    }

    @Test
    void sitesArePersonalAndSurviveReconnect() {
        Activity a = Activity.EMPTY.harvest("land", 0, 300000).harvest("flat", 100, 620000);
        assertTrue(Activity.EMPTY.ready("land", 1));
        assertFalse(a.ready("land", 299999));
        assertTrue(a.ready("land", 300000));
        assertEquals(a.sites(), Activity.decode(a.encode(), 299999));
        assertEquals(java.util.Map.of("flat", 620000L), Activity.decode(a.encode(), 300000));
        assertTrue(Activity.decode(a.encode(), 620000).isEmpty());
        assertEquals(2, a.gather());
    }

    @Test
    void cooperationLimitsAreInclusive() {
        assertTrue(GatherRules.together(10000, 25));
        assertTrue(GatherRules.together(0, 0));
        assertFalse(GatherRules.together(10001, 25));
        assertFalse(GatherRules.together(10000, 25.01));
        assertFalse(GatherRules.together(-1, 0));
    }

    @Test
    void soloCanCollectAllNineIngredients() {
        Set<String> found = new HashSet<>();
        for (var kind : GatherRules.Kind.values()) {
            int rare = 0;
            for (int i = 0; i < 100; i++) {
                String item = kind.roll(i, 15);
                found.add(item);
                if (item.equals(kind.rare)) rare++;
            }
            assertEquals(15, rare);
        }
        assertEquals(
                Set.of(
                        "potato",
                        "brown_mushroom",
                        "herb",
                        "berry",
                        "seaweed",
                        "abalone",
                        "urchin",
                        "clam",
                        "octopus"),
                found);
    }
}
