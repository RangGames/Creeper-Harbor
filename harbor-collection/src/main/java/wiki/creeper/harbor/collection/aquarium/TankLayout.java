package wiki.creeper.harbor.collection.aquarium;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.collection.content.AquariumRules.Tank;
import wiki.creeper.harbor.common.id.FishId;

/** One rig per donated species, rotated independently within each hall's real capacity. */
public final class TankLayout {

    private TankLayout() {}

    public static Map<FishId, String> assign(
            List<FishId> species,
            List<Tank> tanks,
            Set<FishId> deep,
            int visibleMax,
            long rotation) {
        Map<FishId, String> result = new LinkedHashMap<>();
        if (tanks.isEmpty() || species.isEmpty() || visibleMax <= 0) return result;
        int normalSlots = tanks.stream().filter(t -> !t.deep()).mapToInt(Tank::slots).sum();
        int deepSlots = tanks.stream().filter(Tank::deep).mapToInt(Tank::slots).sum();
        List<FishId> regular = new ArrayList<>();
        List<FishId> abyss = new ArrayList<>();
        for (FishId id : species) {
            (deepSlots > 0 && deep.contains(id) ? abyss : regular).add(id);
        }
        int normalCount = Math.min(normalSlots, regular.size());
        int deepCount = Math.min(deepSlots, abyss.size());
        if (visibleMax == 1 && normalCount > 0 && deepCount > 0) {
            // Rotate each queue once per pair of turns, including even-sized queues.
            if (Math.floorMod(rotation, 2) == 0) deepCount = 0;
            else normalCount = 0;
            rotation = Math.floorDiv(rotation, 2);
        }
        // Reserve room for each open hall, then use the remaining slots in the regular tanks.
        deepCount = Math.min(deepCount, visibleMax - (normalCount > 0 ? 1 : 0));
        normalCount = Math.min(normalCount, visibleMax - deepCount);
        fill(result, tanks, false, window(regular, normalCount, rotation));
        fill(result, tanks, true, window(abyss, deepCount, rotation));
        return result;
    }

    private static void fill(
            Map<FishId, String> layout, List<Tank> tanks, boolean deep, List<FishId> fish) {
        int i = 0;
        for (Tank tank : tanks) {
            if (tank.deep() != deep) continue;
            for (int slot = 0; slot < tank.slots() && i < fish.size(); slot++) {
                layout.put(fish.get(i++), tank.id());
            }
        }
    }

    /** Wrap within the queue, including rotations where the last page is only partly full. */
    public static List<FishId> window(List<FishId> species, int visibleMax, long rotation) {
        int n = species.size();
        if (visibleMax <= 0) return List.of();
        if (n <= visibleMax) return List.copyOf(species);
        int start = (int) ((long) Math.floorMod(rotation, n) * visibleMax % n);
        List<FishId> result = new ArrayList<>(visibleMax);
        for (int i = 0; i < visibleMax; i++) {
            result.add(species.get((start + i) % n));
        }
        return result;
    }
}
