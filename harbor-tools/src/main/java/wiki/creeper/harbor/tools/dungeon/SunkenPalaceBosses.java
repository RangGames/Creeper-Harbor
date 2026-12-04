package wiki.creeper.harbor.tools.dungeon;

import static wiki.creeper.harbor.tools.dungeon.RuinParts.CHISELED;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.DARK;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.GOLD;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.LANTERN;

import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Boss halls of dungeon/sunken_palace (proposed): rooms where the boss engine runs a boss fight.
 * The lower part is water (the boss swims there), the upper part dry air, and a plank deck lies at
 * the water surface near the entry, centered on the arena marker. Players swim in through the
 * flooded doorway, surface in the open water in front of the deck and climb onto it. Boss
 * definitions place the deck parts relative to the arena marker: deck spawn [0, 1, 0], boss east of
 * the deck at [{@value #BOSS_DX}, -0.5, 0], wheel and repair spots on the deck.
 */
final class SunkenPalaceBosses {

    private SunkenPalaceBosses() {}

    /** Water surface (top water block) of a hall. */
    static final int SURFACE = 9;

    /** Arena marker x (deck center). */
    static final int ARENA_X = 9;

    /** Boss offset east of the arena marker (bosses/dungeon.yml deck.boss). */
    static final int BOSS_DX = 14;

    private static final Block PLANK = Block.of("spruce_planks");
    private static final Block LOG = Block.of("stripped_dark_oak_log", "axis", "y");
    private static final Block FENCE = Block.of("dark_oak_fence");

    /** Bars in the dry part of a hall (the canvas waterlogs bars by default). */
    private static final Block DRY_BARS = Block.of("iron_bars", "waterlogged", "false");

    /** Common hall: shell, dry upper half, the deck with railings, the entry pool and markers. */
    private static RoomCanvas hall(int sx, int sy, int sz, boolean exit) {
        RoomCanvas cv = new RoomCanvas(sx, sy, sz);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        if (exit) {
            RuinParts.gatedDoor(cv);
        }
        // Dry upper half
        cv.fill(1, SURFACE + 1, 1, sx - 2, sy - 2, sz - 2, RoomCanvas.AIR);
        // Deck x 5..13, z c-6..c+6 at the surface, posts down to the floor at the corners
        for (int x = 5; x <= 13; x++) {
            for (int z = c - 6; z <= c + 6; z++) {
                cv.set(x, SURFACE, z, (x + z) % 5 == 0 ? Block.of("dark_oak_planks") : PLANK);
            }
        }
        for (int[] p :
                new int[][] {
                    {5, c - 6}, {13, c - 6}, {5, c + 6}, {13, c + 6}, {9, c - 6}, {9, c + 6}
                }) {
            cv.fill(p[0], 2, p[1], p[0], SURFACE - 1, p[1], LOG);
        }
        // Railing on the long sides and the boss side, a gap facing the entry pool
        for (int x = 5; x <= 13; x++) {
            cv.set(x, SURFACE + 1, c - 6, FENCE);
            cv.set(x, SURFACE + 1, c + 6, FENCE);
        }
        for (int z = c - 6; z <= c + 6; z++) {
            if (Math.abs(z - c) > 1) {
                cv.set(13, SURFACE + 1, z, FENCE);
            }
        }
        // Lanterns on the deck corners
        for (int[] p : new int[][] {{5, c - 6}, {13, c - 6}, {5, c + 6}, {13, c + 6}}) {
            cv.set(p[0], SURFACE + 2, p[1], "lantern", "hanging", "false");
        }
        // Steps out of the entry pool onto the deck (west edge)
        for (int z = c - 1; z <= c + 1; z++) {
            cv.set(4, SURFACE - 1, z, "spruce_slab", "type", "top", "waterlogged", "true");
        }
        cv.marker(2, 2, c, Kind.SPAWN, 0, "");
        cv.marker(ARENA_X, SURFACE, c, Kind.ARENA, 0, "");
        // Breathing spot: the dry deck (the dungeon oxygen gauge refills in air anyway)
        cv.marker(11, SURFACE + 2, c, Kind.AIR, 0, "");
        return cv;
    }

    /** Pillars rising out of the water with a gold band at the surface. */
    private static void waterPillar(RoomCanvas cv, int x, int z, int top) {
        for (int y = 2; y <= top; y++) {
            Block b =
                    y == SURFACE
                            ? GOLD
                            : y == SURFACE + 1 ? CHISELED : y % 4 == 0 ? DARK : RuinParts.BRICKS;
            cv.set(x, y, z, b);
        }
        cv.set(x, top + 1, z, LANTERN);
    }

    /** Mid boss: the flooded cistern of the palace gate warden (exit gate east, underwater). */
    static RoomCanvas wardenCistern() {
        RoomCanvas cv = hall(45, 22, 31, true);
        int c = RuinParts.center(cv);
        for (int x = 18; x <= 38; x += 10) {
            waterPillar(cv, x, 4, 19);
            waterPillar(cv, x, cv.sz - 5, 19);
        }
        // Sunken arches between the pillars, under water
        for (int x = 18; x <= 38; x++) {
            cv.set(x, 7, 4, DARK);
            cv.set(x, 7, cv.sz - 5, DARK);
        }
        // Pool floor: sand, kelp groves, broken statues
        cv.fill(15, 1, 2, 42, 1, cv.sz - 3, RuinParts.SAND);
        RuinParts.kelpBed(cv, 16, 2, 20, 5, 4, 6, 5, 7, 4, 6, 5, 3);
        RuinParts.kelpBed(cv, 34, cv.sz - 6, 39, cv.sz - 3, 5, 7, 4, 6, 3, 5, 6, 4);
        RuinParts.fallen(cv, 26, c + 7, 1, 0, 5);
        RuinParts.fallen(cv, 30, c - 8, -1, 0, 4);
        // Chandelier above the pool
        for (int y = 16; y <= 20; y++) {
            cv.set(28, y, c, DRY_BARS);
        }
        for (int[] d : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            cv.set(28 + d[0], 15, c + d[1], LANTERN);
        }
        // The warden's gate crest on the east wall above the water
        RuinParts.muralX(
                cv, cv.sx - 1, c - 4, 18, ".G.G.G.G.", "GGGGGGGGG", "GDDDLDDDG", ".GGGGGGG.");
        return cv;
    }

    /**
     * Final boss: the throne hall, the throne on the far wall above the water, chest on the deck.
     */
    static RoomCanvas throneHall() {
        RoomCanvas cv = hall(47, 24, 33, false);
        int c = RuinParts.center(cv);
        for (int x = 18; x <= 42; x += 8) {
            waterPillar(cv, x, 4, 21);
            waterPillar(cv, x, cv.sz - 5, 21);
        }
        cv.fill(15, 1, 2, 44, 1, cv.sz - 3, RuinParts.SAND);
        // Throne dais against the east wall, rising out of the water
        for (int z = c - 5; z <= c + 5; z++) {
            cv.fill(42, 2, z, 45, SURFACE, z, RuinParts.BRICKS);
            cv.set(
                    42,
                    SURFACE + 1,
                    z,
                    "prismarine_brick_stairs",
                    "facing",
                    "west",
                    "waterlogged",
                    "false");
            cv.fill(43, SURFACE + 1, z, 45, SURFACE + 1, z, DARK);
        }
        cv.set(
                44,
                SURFACE + 2,
                c,
                "prismarine_brick_stairs",
                "facing",
                "west",
                "waterlogged",
                "false");
        cv.fill(45, SURFACE + 2, c, 45, SURFACE + 6, c, GOLD);
        cv.fill(45, SURFACE + 3, c - 1, 45, SURFACE + 5, c - 1, GOLD);
        cv.fill(45, SURFACE + 3, c + 1, 45, SURFACE + 5, c + 1, GOLD);
        cv.set(45, SURFACE + 7, c, LANTERN);
        RuinParts.muralX(
                cv,
                cv.sx - 1,
                c - 5,
                21,
                "G.G.G.G.G.G",
                "GGGGGGGGGGG",
                "GLGGLGGLGGL",
                "GGGGGGGGGGG");
        // Two chandeliers
        for (int cx : new int[] {24, 34}) {
            for (int y = 17; y <= 22; y++) {
                cv.set(cx, y, c, DRY_BARS);
            }
            for (int[] d : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                cv.set(cx + d[0], 16, c + d[1], LANTERN);
            }
        }
        RuinParts.kelpBed(cv, 16, 2, 22, 5, 5, 7, 6, 4, 6, 5, 7, 4);
        RuinParts.kelpBed(cv, 16, cv.sz - 6, 22, cv.sz - 3, 6, 4, 7, 5, 4, 6, 5, 7);
        cv.marker(7, SURFACE + 1, c, Kind.CHEST, 0, "east");
        return cv;
    }
}
