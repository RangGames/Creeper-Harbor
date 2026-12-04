package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedMarker;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.DungeonMarker.MobType;

/**
 * Per-run variation inside a room (proposed): glyph sequence length, ring order and time, the mob
 * mix of a wave. Rolled from the run's random, so a run is reproducible from its seed.
 */
final class DungeonVariations {

    private DungeonVariations() {}

    private static final List<MobType> SWAP =
            List.of(MobType.GUARDIAN, MobType.DROWNED, MobType.PUFFERFISH);

    /**
     * Glyph presses: the glyph count, plus zero to two extra presses (glyphs may repeat), plus one
     * with the brittle_glyphs affix.
     */
    static int glyphLength(DungeonRun run, int glyphs) {
        return glyphs + run.random.nextInt(3) + (run.affix("brittle_glyphs") ? 1 : 0);
    }

    /** Each spawn point keeps its mob 70% of the time, else a random small mob. */
    static MobType waveMob(DungeonRun run, MobType type) {
        if (type != MobType.ELDER_GUARDIAN && run.random.nextDouble() < 0.3) {
            return SWAP.get(run.random.nextInt(SWAP.size()));
        }
        return type;
    }

    /**
     * Variation: half the runs swim the rings in their numbered order, a quarter backwards and a
     * quarter in a shuffled order (25% more time). The swift_tide affix takes a quarter of the
     * time.
     */
    static void ringPlan(DungeonRun run, PlacedRoom room) {
        List<Integer> numbers = new ArrayList<>();
        for (PlacedMarker m : room.markers()) {
            if (m.marker().kind() == Kind.RING) {
                numbers.add(m.marker().index());
            }
        }
        numbers.sort(Integer::compare);
        double roll = run.random.nextDouble();
        double time = room.def().seconds();
        if (roll >= 0.5 && roll < 0.75) {
            java.util.Collections.reverse(numbers);
        } else if (roll >= 0.75) {
            java.util.Collections.shuffle(numbers, new java.util.Random(run.seed ^ run.room));
            time *= 1.25;
        }
        if (run.affix("swift_tide")) {
            time *= 0.75;
        }
        run.ringOrder = List.copyOf(numbers);
        run.ringSeconds = Math.max(5, (int) Math.round(time));
    }

    static int orderOf(DungeonRun run, int ring) {
        int i = run.ringOrder.indexOf(ring);
        return i < 0 ? ring : i;
    }
}
