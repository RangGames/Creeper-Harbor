package wiki.creeper.harbor.tools.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import wiki.creeper.harbor.boss.logic.DungeonMarker;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;

/** Check the decorated, serialized palace, independently of the generator's marker registry. */
class PalaceRoutesTest {

    private static final Set<String> START = Set.of("gate_hall", "flooded_stair");
    private static final Set<String> FINAL = Set.of("throne_hall", "throne_room");
    private static final Map<String, String> BOSSES =
            Map.of("warden_cistern", "boss/palace_gate_moray", "throne_hall", "boss/throne_kraken");

    private static final Map<String, List<String>> OBJECTIVES =
            Map.ofEntries(
                    Map.entry("gate_hall", List.of("goal")),
                    Map.entry("flooded_stair", List.of("goal")),
                    Map.entry("glyph_hall", List.of("glyph 1", "glyph 2", "glyph 3", "glyph 4")),
                    Map.entry(
                            "glyph_gallery",
                            List.of(
                                    "glyph 1", "glyph 2", "glyph 3", "glyph 4", "glyph 5",
                                    "glyph 6")),
                    Map.entry(
                            "current_hall",
                            List.of("ring 1", "ring 2", "ring 3", "ring 4", "ring 5")),
                    Map.entry(
                            "ring_shaft",
                            List.of("ring 1", "ring 2", "ring 3", "ring 4", "ring 5")),
                    Map.entry(
                            "guardian_court",
                            List.of(
                                    "mob guardian",
                                    "mob guardian",
                                    "mob guardian",
                                    "mob guardian",
                                    "mob drowned",
                                    "mob drowned")),
                    Map.entry(
                            "drowned_barracks",
                            List.of(
                                    "mob guardian",
                                    "mob guardian",
                                    "mob drowned",
                                    "mob drowned",
                                    "mob drowned",
                                    "mob drowned")),
                    Map.entry("treasure_vault", List.of("chest west")),
                    Map.entry(
                            "warden_crypt",
                            List.of(
                                    "elite guardian",
                                    "mob pufferfish",
                                    "mob pufferfish",
                                    "chest west")),
                    Map.entry("warden_cistern", List.of("arena")),
                    Map.entry("throne_hall", List.of("arena", "chest east")),
                    Map.entry(
                            "throne_room",
                            List.of(
                                    "elite elder_guardian",
                                    "mob guardian",
                                    "mob guardian",
                                    "mob drowned",
                                    "chest west")));

    @TestFactory
    Stream<DynamicTest> routesInFinalNbt() throws IOException {
        Map<String, RoomCanvas> rooms = SunkenPalace.rooms();
        assertEquals(OBJECTIVES.keySet(), rooms.keySet());
        Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
        List<?> bosses = yaml.load(Files.readString(Path.of("../content/bosses/dungeon.yml")));
        return rooms.entrySet().stream()
                .map(
                        entry ->
                                dynamicTest(
                                        entry.getKey(),
                                        () -> {
                                            String name = entry.getKey();
                                            Grid grid = new Grid(entry.getValue());
                                            Set<Point> wet = grid.checkDoorsAndSpawn(name);
                                            Set<Point> deck =
                                                    BOSSES.containsKey(name)
                                                            ? grid.checkBoss(
                                                                    BOSSES.get(name), bosses, wet)
                                                            : Set.of();
                                            grid.checkObjectives(name, wet, deck);
                                        }));
    }

    private record Point(int x, int y, int z) {
        Point add(int dx, int dy, int dz) {
            return new Point(x + dx, y + dy, z + dz);
        }

        Point up() {
            return add(0, 1, 0);
        }

        /** Arena markers are centered in X/Z and use the block's bottom Y. */
        Point offset(Object raw) {
            List<?> v = (List<?>) raw;
            return add(
                    (int) Math.floor(0.5 + ((Number) v.get(0)).doubleValue()),
                    (int) Math.floor(((Number) v.get(1)).doubleValue()),
                    (int) Math.floor(0.5 + ((Number) v.get(2)).doubleValue()));
        }
    }

    private static final List<Point> DIRECTIONS =
            List.of(
                    new Point(1, 0, 0),
                    new Point(-1, 0, 0),
                    new Point(0, 1, 0),
                    new Point(0, -1, 0),
                    new Point(0, 0, 1),
                    new Point(0, 0, -1));

    private static boolean adjacent(Set<Point> reached, Point p) {
        return DIRECTIONS.stream().anyMatch(d -> reached.contains(p.add(d.x, d.y, d.z)));
    }

    /** Six-connected swimming or four-connected walking. No diagonal clipping or flight. */
    private static Set<Point> flood(Point start, Predicate<Point> pass, boolean swim) {
        assertTrue(pass.test(start), "obstructed start " + start);
        Set<Point> reached = new HashSet<>();
        ArrayDeque<Point> queue = new ArrayDeque<>();
        reached.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            Point p = queue.removeFirst();
            for (Point d : DIRECTIONS) {
                if (!swim && d.y != 0) continue;
                Point next = p.add(d.x, d.y, d.z);
                if (!reached.contains(next) && pass.test(next) && reached.add(next))
                    queue.addLast(next);
            }
        }
        return reached;
    }

    private static final class Grid {
        private final int width;
        private final int center;
        private final Map<Point, String> blocks = new HashMap<>();
        private final Map<Point, DungeonMarker> markers = new HashMap<>();

        Grid(RoomCanvas canvas) throws IOException {
            byte[] binary = canvas.toNbt();
            var compiled =
                    wiki.creeper.harbor.boss.logic.RoomBlueprint.decode(binary).orElseThrow();
            var root = Nbt.read(new ByteArrayInputStream(binary));
            List<?> size = (List<?>) root.get("size");
            width = (Integer) size.get(0);
            int depth = (Integer) size.get(2);
            center = depth / 2;
            assertEquals(1, depth % 2);
            List<?> palette = (List<?>) root.get("palette");
            for (Object obj : (List<?>) root.get("blocks")) {
                Map<?, ?> block = (Map<?, ?>) obj;
                List<?> pos = (List<?>) block.get("pos");
                Point p =
                        new Point((Integer) pos.get(0), (Integer) pos.get(1), (Integer) pos.get(2));
                Map<?, ?> state = (Map<?, ?>) palette.get((Integer) block.get("state"));
                String id = (String) state.get("id");
                assertNull(blocks.put(p, id), "duplicate cell " + p);
                if ("minecraft:structure_block".equals(id)) {
                    Map<?, ?> data = (Map<?, ?>) block.get("nbt");
                    assertEquals("DATA", data.get("mode"));
                    markers.put(
                            p, DungeonMarker.parse((String) data.get("metadata")).orElseThrow());
                } else {
                    assertFalse(block.containsKey("nbt"), "orphan marker at " + p);
                }
            }
            assertEquals(width * (Integer) size.get(1) * depth, blocks.size());
            assertEquals(markers.size(), compiled.markers().size());
            assertEquals(blocks.size(), compiled.states().size());
            for (var entry : blocks.entrySet()) {
                Point p = entry.getKey();
                int i = (p.y * depth + p.z) * width + p.x;
                String id = compiled.palette().get(compiled.states().get(i)).split("\\[", 2)[0];
                assertEquals(entry.getValue(), id);
                assertEquals(markers.get(p), compiled.markers().get(i));
            }
            // Match RoomTemplate.markerData. Treat chests as already placed and gates as closed.
            markers.forEach(
                    (p, m) ->
                            blocks.put(
                                    p,
                                    switch (m.kind()) {
                                        case GLYPH -> "minecraft:chiseled_stone_bricks";
                                        case GATE -> "minecraft:iron_bars";
                                        case CHEST -> "minecraft:chest";
                                        case ARENA -> "minecraft:spruce_planks";
                                        default ->
                                                dryAbove(p) ? "minecraft:air" : "minecraft:water";
                                    }));
        }

        private boolean dryAbove(Point p) {
            Point above = p.up();
            while (markers.containsKey(above)) above = above.up();
            return air(above);
        }

        private boolean air(Point p) {
            return "minecraft:air".equals(blocks.get(p));
        }

        private boolean swims(Point p) {
            return switch (blocks.getOrDefault(p, "")) {
                case "minecraft:water",
                        "minecraft:kelp",
                        "minecraft:kelp_plant",
                        "minecraft:seagrass",
                        "minecraft:tall_seagrass" ->
                        true;
                default -> false;
            };
        }

        private List<Point> points(Kind kind) {
            return markers.entrySet().stream()
                    .filter(e -> e.getValue().kind() == kind)
                    .map(Map.Entry::getKey)
                    .toList();
        }

        Set<Point> checkDoorsAndSpawn(String name) {
            Point spawn = new Point(2, 2, center);
            assertEquals(List.of(spawn), points(Kind.SPAWN));
            Set<Point> wet = flood(spawn, this::swims, true);
            assertTrue(wet.contains(spawn.up()), "spawn headroom");
            Set<Point> gates = new HashSet<>(points(Kind.GATE));
            assertEquals(FINAL.contains(name) ? 0 : 12, gates.size());
            // Every legal adjacency uses this same three-by-four opening across both end walls.
            for (int y = 2; y <= 5; y++) {
                for (int z = center - 1; z <= center + 1; z++) {
                    Point entry = new Point(0, y, z);
                    assertEquals(!START.contains(name), wet.contains(entry), "entry " + entry);
                    Point exit = new Point(width - 1, y, z);
                    assertFalse(wet.contains(exit), "exit must start closed " + exit);
                    if (!FINAL.contains(name)) {
                        assertTrue(gates.contains(exit), "missing gate " + exit);
                        assertTrue(wet.contains(exit.add(-1, 0, 0)), "inaccessible gate " + exit);
                    }
                }
            }
            return wet;
        }

        void checkObjectives(String name, Set<Point> wet, Set<Point> deck) {
            List<String> actual =
                    markers.values().stream()
                            .filter(
                                    m ->
                                            m.kind() != Kind.SPAWN
                                                    && m.kind() != Kind.GATE
                                                    && m.kind() != Kind.AIR)
                            .map(DungeonMarker::metadata)
                            .sorted()
                            .toList();
            assertEquals(OBJECTIVES.get(name).stream().sorted().toList(), actual);
            assertEquals(1, points(Kind.AIR).size());
            for (var entry : markers.entrySet()) {
                Point p = entry.getKey();
                String label = entry.getValue().metadata() + " at " + p;
                switch (entry.getValue().kind()) {
                    case GOAL, MOB, ELITE -> assertTrue(wet.contains(p), label);
                    case GLYPH, CHEST -> assertTrue(adjacent(wet, p) || adjacent(deck, p), label);
                    case RING -> {
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                assertTrue(
                                        wet.contains(p.add(0, dy, dz)),
                                        label + " obstructed aperture");
                            }
                        }
                        assertTrue(
                                wet.contains(p.add(-1, 0, 0)) && wet.contains(p.add(1, 0, 0)),
                                label);
                    }
                    case AIR -> {
                        if (deck.isEmpty()) {
                            assertTrue(wet.contains(p), label);
                            assertTrue(
                                    wet.contains(p.up())
                                            && air(p.up().up())
                                            && air(p.up().up().up())
                                            && hasSurface(p, wet),
                                    label + " no route to the dry air chamber");
                        } else {
                            assertTrue(air(p) && deck.contains(p.add(0, -1, 0)), label);
                        }
                    }
                    default -> {
                        // Spawn, gates and arena have separate checks.
                    }
                }
            }
        }

        /**
         * The central ascent and the surrounding water must connect to the breathing bell. Require
         * a connected ascent to two dry blocks within oxygen recovery range, without walking
         * through the rim.
         */
        private boolean hasSurface(Point marker, Set<Point> wet) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Point mouth = marker.add(dx, 1, dz);
                    if (wet.contains(mouth) && air(mouth.up()) && air(mouth.up().up())) return true;
                }
            }
            return false;
        }

        private boolean walks(Point p) {
            Point floor = p.add(0, -1, 0);
            return blocks.containsKey(floor)
                    && !air(floor)
                    && !swims(floor)
                    && air(p)
                    && air(p.up());
        }

        Set<Point> checkBoss(String id, List<?> bosses, Set<Point> wet) {
            Map<?, ?> boss =
                    bosses.stream()
                            .map(row -> (Map<?, ?>) row)
                            .filter(row -> id.equals(row.get("id")))
                            .findFirst()
                            .orElseThrow();
            Map<?, ?> arena = (Map<?, ?>) boss.get("arena");
            assertEquals("dungeon", arena.get("mode"));
            Map<?, ?> deck = (Map<?, ?>) arena.get("deck");
            Point base = new Point(9, 9, center);
            assertEquals(List.of(base), points(Kind.ARENA));

            // Swim up beside the west edge, then climb the single-block lip onto the dry deck.
            Point pool = base.add(-5, 0, 0);
            assertTrue(wet.contains(pool) && air(pool.up()) && air(pool.up().up()), "entry pool");
            assertEquals("minecraft:spruce_slab", blocks.get(pool.add(0, -1, 0)));
            Set<Point> walk = flood(pool.add(1, 1, 0), this::walks, false);
            assertTrue(walk.contains(base.offset(deck.get("spawn"))), "deck spawn");
            assertTrue(walk.contains(base.offset(deck.get("wheel"))), "wheel");
            List<?> repairs = (List<?>) deck.get("repair");
            assertEquals(4, repairs.size());
            for (Object repair : repairs)
                assertTrue(walk.contains(base.offset(repair)), "repair " + repair);
            Point target = base.offset(deck.get("boss"));
            assertEquals(base.add(14, -1, 0), target);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    Point at = target.add(x, 0, z);
                    assertTrue(wet.contains(at) && wet.contains(at.up()), "boss pool " + at);
                    for (int y = 2; y <= 5; y++) {
                        assertTrue(air(at.add(0, y, 0)), "boss clearance " + at);
                    }
                }
            }
            for (int x = base.x; x <= target.x; x++) {
                assertTrue(air(new Point(x, base.y + 2, center)), "boss sight line at x=" + x);
            }
            return walk;
        }
    }
}
