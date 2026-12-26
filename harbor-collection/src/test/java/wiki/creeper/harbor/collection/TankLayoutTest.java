package wiki.creeper.harbor.collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.collection.aquarium.TankLayout;
import wiki.creeper.harbor.collection.content.AquariumRules.Tank;
import wiki.creeper.harbor.collection.content.Box;
import wiki.creeper.harbor.common.id.FishId;

/** Tank layout: deep-sea hall separation, tank slot counts, concurrent display cap and rotation. */
class TankLayoutTest {

    private static FishId fish(int i) {
        return FishId.parse("fish/f" + i);
    }

    private static List<FishId> fish(int from, int to) {
        List<FishId> list = new ArrayList<>();
        for (int i = from; i < to; i++) {
            list.add(fish(i));
        }
        return list;
    }

    private static Tank tank(String id, int slots, boolean deep) {
        return new Tank(id, Box.of(0, 0, 0, 3, 3, 3), slots, 0, deep, null);
    }

    @Test
    void fillsTanksInOrderAndSeparatesDeep() {
        List<Tank> tanks = List.of(tank("a", 2, false), tank("b", 2, false), tank("deep", 2, true));
        Map<FishId, String> layout =
                TankLayout.assign(fish(0, 6), tanks, Set.of(fish(1), fish(4)), 40, 0);
        assertEquals("a", layout.get(fish(0)));
        assertEquals("deep", layout.get(fish(1)));
        assertEquals("a", layout.get(fish(2)));
        assertEquals("b", layout.get(fish(3)));
        assertEquals("deep", layout.get(fish(4)));
        assertEquals("b", layout.get(fish(5)));
    }

    @Test
    void deepFishGoToNormalTanksWhenDeepHallClosed() {
        Map<FishId, String> layout =
                TankLayout.assign(fish(0, 2), List.of(tank("a", 5, false)), Set.of(fish(1)), 40, 0);
        assertEquals("a", layout.get(fish(1)));
    }

    @Test
    void overflowBeyondSlotsIsHidden() {
        Map<FishId, String> layout =
                TankLayout.assign(fish(0, 5), List.of(tank("a", 3, false)), Set.of(), 40, 0);
        assertEquals(3, layout.size());
        assertFalse(layout.containsKey(fish(4)));
    }

    @Test
    void windowRotatesWhenOverVisibleMax() {
        List<FishId> all = fish(0, 5);
        assertEquals(all, TankLayout.window(all, 10, 7));
        assertEquals(List.of(fish(0), fish(1)), TankLayout.window(all, 2, 0));
        assertEquals(List.of(fish(2), fish(3)), TankLayout.window(all, 2, 1));
        assertEquals(List.of(fish(4), fish(0)), TankLayout.window(all, 2, 2));
    }

    @Test
    void thirtySeventhSpeciesIsNotStrandedBelowGlobalLimit() {
        var tanks =
                List.of(
                        tank("a", 10, false),
                        tank("b", 10, false),
                        tank("c", 8, false),
                        tank("d", 8, false));
        var all = fish(0, 37);
        var first = TankLayout.assign(all, tanks, Set.of(), 40, 0);
        var second = TankLayout.assign(all, tanks, Set.of(), 40, 1);
        assertEquals(36, first.size());
        assertFalse(first.containsKey(fish(36)));
        assertEquals("a", second.get(fish(36)));
        assertEquals(36, second.size());
    }

    @Test
    void bothHallsRotateIndependentlyWithoutExceedingTheCap() {
        var tanks = List.of(tank("surface", 36, false), tank("abyss", 10, true));
        var all = fish(0, 140);
        var deep = Set.copyOf(fish(89, 140));
        var seen = new java.util.HashSet<FishId>();
        for (int turn = 0; turn < 6; turn++) {
            var shown = TankLayout.assign(all, tanks, deep, 40, turn);
            assertEquals(40, shown.size());
            assertEquals(10, shown.values().stream().filter("abyss"::equals).count());
            shown.forEach((id, hall) -> assertEquals(deep.contains(id), hall.equals("abyss")));
            seen.addAll(shown.keySet());
        }
        assertEquals(Set.copyOf(all), seen);
    }

    @Test
    void evenTwoQueuesCanShareASingleVisibleSlot() {
        var tanks = List.of(tank("a", 2, false), tank("b", 1, true));
        var seen = new java.util.HashSet<FishId>();
        for (int turn = 0; turn < 8; turn++) {
            var shown = TankLayout.assign(fish(0, 8), tanks, Set.copyOf(fish(4, 8)), 1, turn);
            assertEquals(1, shown.size());
            seen.addAll(shown.keySet());
        }
        assertEquals(Set.copyOf(fish(0, 8)), seen);
        assertEquals(List.of(), TankLayout.window(fish(0, 1), 0, Long.MAX_VALUE));
    }
}
