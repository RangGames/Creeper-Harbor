package wiki.creeper.harbor.tools.arena;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Generates the field boss arenas (content/structures/boss/&lt;name&gt;.nbt, {@code ./gradlew
 * dungeonStructures}, proposed). An arena is the platform the party fights on: the boss engine
 * places it at the slot center when a fight starts and puts the original blocks back afterwards
 * (bosses/*.yml {@code arena.structure}). Only the built cells are in the file, so the sea, lava or
 * void around the platform stays as it is.
 *
 * <p>Coordinates here are relative to the slot center: the center block is the deck floor under the
 * spawn (deck.spawn is [0, 1, 0]), -z is the side the boss comes up on. Every arena keeps the floor
 * flat and free within |x| &lt;= 3, z -3..4, where the deck points of the boss definitions are.
 */
public final class BossArenas {

    private BossArenas() {}

    /**
     * A built arena.
     *
     * @param canvas the blocks
     * @param cx canvas x of the slot center
     * @param deck canvas y of the slot center (the deck floor)
     * @param cz canvas z of the slot center
     */
    public record Arena(RoomCanvas canvas, int cx, int deck, int cz) {

        /** Structure corner relative to the slot center (bosses/*.yml arena.structure.origin). */
        public List<Integer> origin() {
            return List.of(-cx, -deck, -cz);
        }

        /** Block at an offset from the slot center. */
        public Block at(int dx, int dy, int dz) {
            return canvas.get(cx + dx, deck + dy, cz + dz);
        }
    }

    /** Footprint of a layer, in offsets from the slot center. */
    @FunctionalInterface
    private interface Shape {
        boolean has(int dx, int dz);
    }

    /** A canvas addressed by offsets from the slot center. */
    private static final class Pad {
        final RoomCanvas cv;
        final int cx;
        final int deck;
        final int cz;

        Pad(int halfX, int north, int south, int below, int above) {
            this.cv =
                    new RoomCanvas(
                            2 * halfX + 1, below + above + 1, north + south + 1, RoomCanvas.VOID);
            this.cx = halfX;
            this.deck = below;
            this.cz = north;
        }

        void set(int dx, int dy, int dz, Block block) {
            cv.set(cx + dx, deck + dy, cz + dz, block);
        }

        void column(int dx, int dz, int y1, int y2, Block block) {
            for (int dy = y1; dy <= y2; dy++) {
                set(dx, dy, dz, block);
            }
        }

        void layer(Shape shape, int dy, Block block) {
            for (int dx = -cx; dx <= cx; dx++) {
                for (int dz = -cz; dz < cv.sz - cz; dz++) {
                    if (shape.has(dx, dz)) {
                        set(dx, dy, dz, block);
                    }
                }
            }
        }

        /** Sets the block on every cell at the rim of the shape. */
        void rim(Shape shape, int dy, Block block) {
            layer((dx, dz) -> edge(shape, dx, dz), dy, block);
        }

        Arena done() {
            return new Arena(cv, cx, deck, cz);
        }
    }

    private static boolean edge(Shape shape, int dx, int dz) {
        return shape.has(dx, dz)
                && !(shape.has(dx + 1, dz)
                        && shape.has(dx - 1, dz)
                        && shape.has(dx, dz + 1)
                        && shape.has(dx, dz - 1));
    }

    /**
     * A block above the water: slabs, walls and bars are dry (the room canvas waterlogs them by
     * default because dungeon rooms are flooded).
     */
    private static Block b(String name, String... kv) {
        Block block = Block.of(name, kv);
        if (!block.props().containsKey("waterlogged")) {
            return block;
        }
        Map<String, String> props = new TreeMap<>(block.props());
        boolean given = false;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            given |= kv[i].equals("waterlogged");
        }
        if (!given) {
            props.put("waterlogged", "false");
        }
        return new Block(block.name(), props);
    }

    private static final Block LANTERN = b("lantern", "hanging", "false");

    /** Arena name → arena (structure path {@code boss/<name>}). */
    public static Map<String, Arena> all() {
        Map<String, Arena> out = new LinkedHashMap<>();
        out.put("swamp_raft", swampRaft());
        out.put("wreck_deck", wreckDeck());
        out.put("ice_floe", iceFloe());
        out.put("trench_barge", trenchBarge());
        out.put("lord_galleon", lordGalleon());
        out.put("basalt_platform", basaltPlatform());
        out.put("void_platform", voidPlatform());
        return out;
    }

    /** Structure path under content/structures/ (no extension), as bosses/*.yml refer to it. */
    public static String path(String name) {
        return "boss/" + name;
    }

    /** Writes every arena; returns the written files. */
    public static List<Path> write(Path contentDir) throws IOException {
        List<Path> written = new ArrayList<>();
        for (var arena : all().entrySet()) {
            Path file = contentDir.resolve("structures").resolve(path(arena.getKey()) + ".nbt");
            Files.createDirectories(file.getParent());
            Files.write(file, arena.getValue().canvas().toNbt());
            written.add(file);
        }
        return written;
    }

    // ------------------------------------------------------------------ Shapes

    /** Octagon of the given radius (corners cut at half the radius). */
    private static Shape oct(int r) {
        return (dx, dz) ->
                Math.abs(dx) <= r && Math.abs(dz) <= r && Math.abs(dx) + Math.abs(dz) <= r + r / 2;
    }

    /**
     * Ship deck: the bow tapers to a point at {@code -bow}, full half width {@code w} behind it, a
     * narrower transom at {@code stern}. {@code inset} shrinks it (the hull below the waterline).
     */
    private static Shape hull(int w, int bow, int stern, int inset) {
        return (dx, dz) -> {
            if (dz < -bow || dz > stern) {
                return false;
            }
            int half = dz == stern ? w - 1 : Math.min(w, dz + bow);
            return Math.abs(dx) <= half - inset;
        };
    }

    /**
     * A ship: plank deck with an accent row every fourth row, a hull narrowing three layers down
     * and a bulwark one block high around the deck.
     */
    private static void ship(
            Pad p, int w, int bow, int stern, Block deck, Block accent, Block hull, Block bulwark) {
        Shape top = hull(w, bow, stern, 0);
        p.layer(top, 0, deck);
        p.layer((dx, dz) -> top.has(dx, dz) && Math.floorMod(dz, 4) == 0, 0, accent);
        p.layer(top, -1, hull);
        p.layer(hull(w, bow, stern, 1), -2, hull);
        p.layer(hull(w, bow, stern, 2), -3, hull);
        p.rim(top, 1, bulwark);
    }

    /** A post with a light on the bulwark. */
    private static void lamp(Pad p, int dx, int dz, Block post, Block light) {
        p.set(dx, 2, dz, post);
        p.set(dx, 3, dz, light);
    }

    /** Four pillars near the corners of a platform, a light on each. */
    private static void pillars(Pad p, Block pillar, Block light, int height) {
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                p.column(6 * sx, 5 * sz, 1, height, pillar);
                p.set(6 * sx, height + 1, 5 * sz, light);
            }
        }
    }

    // ------------------------------------------------------------------ Arenas

    /** boss/swamp_catfish: a mangrove raft on stilts with a lean-to at the stern. */
    private static Arena swampRaft() {
        Pad p = new Pad(8, 9, 10, 6, 5);
        Shape raft = (dx, dz) -> Math.abs(dx) <= 5 && dz >= -6 && dz <= 7;
        p.layer(raft, 0, b("mangrove_planks"));
        p.layer(raft, -1, b("mangrove_log", "axis", "z"));
        p.layer(
                (dx, dz) -> raft.has(dx, dz) && Math.abs(dx) == 5,
                0,
                b("stripped_mangrove_log", "axis", "z"));
        p.layer(
                (dx, dz) -> raft.has(dx, dz) && (dz == -6 || dz == 7),
                0,
                b("stripped_mangrove_log", "axis", "x"));
        Block fence = b("mangrove_fence");
        for (int side = -1; side <= 1; side += 2) {
            // Stilts under the corners
            p.column(5 * side, -6, -6, -2, b("mangrove_log", "axis", "y"));
            p.column(5 * side, 7, -6, -2, b("mangrove_log", "axis", "y"));
            // Side rails with a boarding gap in the middle
            for (int dz = -5; dz <= 6; dz++) {
                if (dz != 0 && dz != 1) {
                    p.set(5 * side, 1, dz, fence);
                }
            }
            // Corner lamps
            p.column(5 * side, -6, 1, 2, fence);
            p.set(5 * side, 3, -6, LANTERN);
            p.column(5 * side, 7, 1, 2, fence);
            p.set(5 * side, 3, 7, LANTERN);
            // Lean-to posts
            p.column(4 * side, 5, 1, 3, fence);
            p.column(4 * side, 7, 1, 3, fence);
            // Moss in the bow corners
            p.set(4 * side, 1, -5, b("moss_carpet"));
            p.set(3 * side, 1, -5, b("moss_carpet"));
            p.set(4 * side, 1, -4, b("moss_carpet"));
            // Lily pads on the water beside the raft
            p.set(7 * side, 1, -3 * side, b("lily_pad"));
            p.set(8 * side, 1, 2 * side, b("lily_pad"));
            p.set(7 * side, 1, 5, b("lily_pad"));
        }
        for (int dx = -4; dx <= 4; dx++) {
            if (p.cv.get(p.cx + dx, p.deck + 1, p.cz + 7).equals(RoomCanvas.VOID)) {
                p.set(dx, 1, 7, fence);
            }
        }
        p.layer(
                (dx, dz) -> Math.abs(dx) <= 5 && dz >= 4 && dz <= 8,
                4,
                b("mangrove_slab", "type", "bottom"));
        return p.done();
    }

    /** boss/wreck_moray: the deck of a wreck, its mast broken off and lying in the water. */
    private static Arena wreckDeck() {
        Pad p = new Pad(12, 12, 10, 3, 6);
        Block dark = b("dark_oak_planks");
        ship(p, 5, 10, 8, b("spruce_planks"), dark, dark, dark);
        Block fence = b("dark_oak_fence");
        for (int side = -1; side <= 1; side += 2) {
            lamp(p, 5 * side, -4, fence, LANTERN);
            lamp(p, 5 * side, 6, fence, LANTERN);
            p.set(4 * side, 1, 7, b("barrel", "facing", "up"));
        }
        // Broken bulwark
        p.set(5, 1, 1, RoomCanvas.VOID);
        p.set(5, 1, 2, RoomCanvas.VOID);
        p.set(-5, 1, -2, RoomCanvas.VOID);
        // Mast stump behind the helm; the rest floats off the port side with its sail
        p.column(0, 6, 1, 3, b("dark_oak_log", "axis", "y"));
        p.set(0, 4, 6, fence);
        for (int dz = -3; dz <= 5; dz++) {
            p.set(-8, 0, dz, b("dark_oak_log", "axis", "z"));
        }
        for (int dz = -1; dz <= 3; dz++) {
            p.set(-7, 0, dz, b("white_wool"));
        }
        return p.done();
    }

    /** boss/white_sturgeon: an ice floe with a plank mat (snow on top: ice is slippery). */
    private static Arena iceFloe() {
        Pad p = new Pad(10, 10, 10, 4, 6);
        Shape floe = oct(8);
        p.layer(floe, 0, b("snow_block"));
        p.layer((dx, dz) -> Math.abs(dx) <= 3 && dz >= -3 && dz <= 4, 0, b("spruce_planks"));
        p.layer(floe, -1, b("packed_ice"));
        p.layer(oct(6), -2, b("packed_ice"));
        p.layer(oct(4), -3, b("blue_ice"));
        p.layer(oct(2), -4, b("blue_ice"));
        // Broken rim: every other block stands up
        p.layer(
                (dx, dz) -> edge(floe, dx, dz) && Math.floorMod(dx + dz, 2) == 0,
                1,
                b("packed_ice"));
        for (int side = -1; side <= 1; side += 2) {
            // Ice spikes: taller on the boss side
            p.column(6 * side, -5, 1, 4, b("packed_ice"));
            p.set(6 * side, 5, -5, b("blue_ice"));
            p.column(6 * side, 5, 1, 2, b("packed_ice"));
            p.set(6 * side, 3, 5, b("blue_ice"));
            // Lamps at the corners of the mat
            p.set(4 * side, 1, -4, b("spruce_fence"));
            p.set(4 * side, 2, -4, LANTERN);
            p.set(4 * side, 1, 5, b("spruce_fence"));
            p.set(4 * side, 2, 5, LANTERN);
        }
        return p.done();
    }

    /** boss/trench_giant_squid, boss/trench_lord_story: a research barge with floor lights. */
    private static Arena trenchBarge() {
        Pad p = new Pad(8, 13, 11, 3, 6);
        Block deepslate = b("polished_deepslate");
        ship(p, 6, 11, 9, b("dark_prismarine"), deepslate, deepslate, b("waxed_cut_copper"));
        Block bars = b("iron_bars");
        Block light = b("sea_lantern");
        for (int side = -1; side <= 1; side += 2) {
            for (int dz = -4; dz <= 8; dz += 4) {
                p.set(3 * side, 0, dz, light);
            }
            lamp(p, 6 * side, -4, bars, light);
            lamp(p, 6 * side, 7, bars, light);
        }
        // Signal mast on the transom
        p.column(0, 9, 2, 4, bars);
        p.set(0, 5, 9, light);
        return p.done();
    }

    /** boss/trench_lord_raid: a galleon deck, one mast with two sails behind the helm. */
    private static Arena lordGalleon() {
        Pad p = new Pad(9, 16, 13, 3, 14);
        Block dark = b("dark_oak_planks");
        ship(p, 7, 14, 11, b("spruce_planks"), dark, dark, dark);
        Block fence = b("dark_oak_fence");
        for (int side = -1; side <= 1; side += 2) {
            lamp(p, 7 * side, -6, fence, LANTERN);
            lamp(p, 7 * side, 1, fence, LANTERN);
            lamp(p, 7 * side, 9, fence, LANTERN);
            p.set(6 * side, 1, 10, b("barrel", "facing", "up"));
        }
        Block wool = b("white_wool");
        for (int dx = -4; dx <= 4; dx++) {
            p.column(dx, 8, 3, 6, wool);
            p.set(dx, 7, 8, b("dark_oak_log", "axis", "x"));
        }
        for (int dx = -3; dx <= 3; dx++) {
            p.column(dx, 8, 9, 10, wool);
            p.set(dx, 11, 8, b("dark_oak_log", "axis", "x"));
        }
        p.column(0, 8, 1, 12, b("dark_oak_log", "axis", "y"));
        p.set(0, 13, 8, fence);
        return p.done();
    }

    /** boss/flame_king_carp: a blackstone platform on a basalt core over the lava. */
    private static Arena basaltPlatform() {
        Pad p = new Pad(10, 10, 10, 6, 6);
        Shape top = oct(8);
        p.layer(top, 0, b("polished_blackstone_bricks"));
        for (int side = -1; side <= 1; side += 2) {
            p.set(3 * side, 0, 3, b("gilded_blackstone"));
            p.set(3 * side, 0, -3, b("gilded_blackstone"));
            p.set(6 * side, 0, 0, b("shroomlight"));
            p.set(0, 0, 6 * side, b("shroomlight"));
        }
        p.layer(top, -1, b("blackstone"));
        p.layer(oct(6), -2, b("basalt", "axis", "y"));
        p.layer(oct(4), -3, b("basalt", "axis", "y"));
        for (int dy = -6; dy <= -4; dy++) {
            p.layer(oct(2), dy, b("basalt", "axis", "y"));
        }
        p.rim(top, 1, b("polished_blackstone_wall"));
        pillars(p, b("polished_basalt", "axis", "y"), b("soul_lantern", "hanging", "false"), 4);
        return p.done();
    }

    /** boss/void_nebula: an end stone platform on an obsidian point over the void. */
    private static Arena voidPlatform() {
        Pad p = new Pad(10, 10, 10, 6, 6);
        Shape top = oct(8);
        p.layer(top, 0, b("end_stone_bricks"));
        p.layer(
                (dx, dz) -> top.has(dx, dz) && Math.max(Math.abs(dx), Math.abs(dz)) == 5,
                0,
                b("purpur_block"));
        p.layer(oct(7), -1, b("obsidian"));
        p.layer(oct(5), -2, b("obsidian"));
        p.layer(oct(3), -3, b("obsidian"));
        p.layer(oct(1), -4, b("crying_obsidian"));
        p.layer(oct(1), -5, b("crying_obsidian"));
        p.rim(top, 1, b("end_stone_brick_wall"));
        pillars(p, b("purpur_pillar", "axis", "y"), b("end_rod", "facing", "up"), 4);
        return p.done();
    }
}
