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
    interface Shape {
        boolean has(int dx, int dz);
    }

    /** A canvas addressed by offsets from the slot center. */
    static final class Pad {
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

    static boolean edge(Shape shape, int dx, int dz) {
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
    static Block b(String name, String... kv) {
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

    static final Block LANTERN = b("lantern", "hanging", "false");

    /** Arena name → arena (structure path {@code boss/<name>}). */
    public static Map<String, Arena> all() {
        Map<String, Arena> out = new LinkedHashMap<>();
        out.put("swamp_raft", BossShips.swampBoat());
        out.put("wreck_deck", BossShips.wreck());
        out.put("ice_floe", iceFloe());
        out.put("trench_barge", BossShips.researchShip());
        out.put("lord_galleon", BossShips.galleon());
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
    static Shape oct(int r) {
        return (dx, dz) ->
                Math.abs(dx) <= r && Math.abs(dz) <= r && Math.abs(dx) + Math.abs(dz) <= r + r / 2;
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
        // Shade roofs on the pillars: the heat mechanic's shade points (bosses/dimension.yml) are
        // under them
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                for (int ax = 4; ax <= 7; ax++) {
                    for (int az = 3; az <= 6; az++) {
                        p.set(
                                ax * sx,
                                5,
                                az * sz,
                                b("polished_blackstone_brick_slab", "type", "bottom"));
                    }
                }
                p.set(5 * sx, 4, 4 * sz, b("soul_lantern", "hanging", "true"));
            }
        }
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
