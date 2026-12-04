package wiki.creeper.harbor.boss.logic;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.content.DungeonDef.Room;

/**
 * Random dungeon plan (proposed, pure logic): which rooms a run gets and in which order, from the
 * dungeon's layout steps, and the affixes of a game day. The same seed always gives the same plan
 * and the same day the same affixes on every server.
 */
public final class DungeonPlan {

    private DungeonPlan() {}

    /** One position of the run. */
    public sealed interface Slot {
        /** Rooms that may end up in this position. */
        List<Room> options();
    }

    /** A known room. */
    public record Fixed(Room room) implements Slot {
        @Override
        public List<Room> options() {
            return List.of(room);
        }
    }

    /** The party chooses one of two rooms when it gets here. */
    public record Branch(Room first, Room second) implements Slot {
        @Override
        public List<Room> options() {
            return List.of(first, second);
        }
    }

    /** Plan of a run (rooms in file order when the dungeon has no layout). */
    public static List<Slot> roll(DungeonDef def, long seed) {
        List<Slot> out = new ArrayList<>();
        if (def.layout().isEmpty()) {
            def.rooms().forEach(r -> out.add(new Fixed(r)));
            return out;
        }
        SplittableRandom random = new SplittableRandom(seed);
        Set<String> used = new HashSet<>();
        for (DungeonDef.Step step : def.layout()) {
            switch (step.kind()) {
                case PICK -> out.add(new Fixed(pick(def, step.groups().getFirst(), used, random)));
                case SHUFFLE -> {
                    List<Room> picked = new ArrayList<>();
                    for (String g : step.groups()) {
                        picked.add(pick(def, g, used, random));
                    }
                    shuffle(picked, random);
                    picked.forEach(r -> out.add(new Fixed(r)));
                }
                case BRANCH -> {
                    Room a = pick(def, step.groups().get(0), used, random);
                    Room b = pick(def, step.groups().get(1), used, random);
                    out.add(new Branch(a, b));
                }
            }
        }
        return out;
    }

    /** A random unused room of the group (any room of it when all were used). */
    private static Room pick(DungeonDef def, String group, Set<String> used, SplittableRandom r) {
        List<Room> rooms = def.group(group);
        if (rooms.isEmpty()) {
            throw new IllegalStateException("layout group without rooms: " + group);
        }
        List<Room> free = rooms.stream().filter(x -> !used.contains(x.id())).toList();
        List<Room> from = free.isEmpty() ? rooms : free;
        Room room = from.get(r.nextInt(from.size()));
        used.add(room.id());
        return room;
    }

    private static <T> void shuffle(List<T> list, SplittableRandom r) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = r.nextInt(i + 1);
            T t = list.get(i);
            list.set(i, list.get(j));
            list.set(j, t);
        }
    }

    /** Affixes active on the game day (the same for everyone that day). */
    public static List<DungeonDef.Affix> today(DungeonDef def, LocalDate day) {
        List<DungeonDef.Affix> pool = new ArrayList<>(def.affixes());
        int n = Math.min(def.affixesPerDay(), pool.size());
        if (n <= 0) {
            return List.of();
        }
        long seed = day.toEpochDay() * 0x9E3779B97F4A7C15L ^ def.id().toString().hashCode();
        shuffle(pool, new SplittableRandom(seed));
        return List.copyOf(pool.subList(0, n));
    }

    /** Whether the affix is active. */
    public static boolean has(List<DungeonDef.Affix> affixes, String id) {
        return affixes.stream().anyMatch(a -> a.id().equals(id));
    }

    /**
     * Clear reward multiplier: 1 + affix rewards + bonus rooms cleared.
     *
     * @param bonus sum of {@link Room#bonus()} of the cleared rooms
     */
    public static double rewardMultiplier(List<DungeonDef.Affix> affixes, double bonus) {
        double m = 1 + bonus;
        for (DungeonDef.Affix a : affixes) {
            m += a.reward();
        }
        return Math.max(0, m);
    }

    /**
     * Glyph order with {@code length} presses over the glyphs (no glyph twice in a row), so a
     * longer sequence can repeat glyphs.
     */
    public static List<Integer> glyphOrder(List<Integer> glyphs, int length, long seed) {
        List<Integer> sorted = new ArrayList<>(glyphs);
        sorted.sort(Integer::compare);
        SplittableRandom r = new SplittableRandom(seed);
        List<Integer> base = new ArrayList<>(sorted);
        shuffle(base, r);
        List<Integer> out = new ArrayList<>(base);
        while (out.size() < length && sorted.size() > 1) {
            int last = out.getLast();
            int next;
            do {
                next = sorted.get(r.nextInt(sorted.size()));
            } while (next == last);
            out.add(next);
        }
        return out.size() > length ? List.copyOf(out.subList(0, length)) : List.copyOf(out);
    }
}
