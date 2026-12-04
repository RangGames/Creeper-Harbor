package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedMarker;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.DungeonMarker.MobType;

/**
 * Per-run variation inside a room (proposed): only changes a player can read on screen. The glyph
 * sequence may be longer (the tracker counts presses) and a battle room may bring one more wave
 * (the tracker counts waves). Rings keep their numbered order and the mob mix is the room's own: a
 * reversed or shuffled ring course and mobs swapped for pufferfish read as bugs in play.
 */
final class DungeonVariations {

    private DungeonVariations() {}

    /**
     * Glyph presses: the glyph count, plus zero to two extra presses (glyphs may repeat), plus one
     * with the brittle_glyphs affix.
     */
    static int glyphLength(DungeonRun run, int glyphs) {
        return glyphs + run.random.nextInt(3) + (run.affix("brittle_glyphs") ? 1 : 0);
    }

    /** The spawn point's own mob (kept as the single place to vary the mix later). */
    static MobType waveMob(DungeonRun run, MobType type) {
        return type;
    }

    /** Rings in their numbered order; the swift_tide affix takes a quarter of the time. */
    static void ringPlan(DungeonRun run, PlacedRoom room) {
        List<Integer> numbers = new ArrayList<>();
        for (PlacedMarker m : room.markers()) {
            if (m.marker().kind() == Kind.RING) {
                numbers.add(m.marker().index());
            }
        }
        numbers.sort(Integer::compare);
        double time = room.def().seconds();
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
