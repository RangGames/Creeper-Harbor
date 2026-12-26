package wiki.creeper.harbor.tools.dungeon;

import static wiki.creeper.harbor.tools.dungeon.RuinParts.CHISELED;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.DARK;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.GOLD;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.LANTERN;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.ROUGH;

import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Extra rooms of dungeon/sunken_palace for the random layout (proposed): a second room for each
 * group (start, puzzle, course, battle) and the two branch rooms (an easy treasure vault and the
 * warden's crypt with a mini elite). Same building rules as {@link SunkenPalace}: entry wall x = 0,
 * exit gate at x = sx - 1, odd depth, an air bell in every room.
 */
final class SunkenPalaceExtra {

    private SunkenPalaceExtra() {}

    private static void spawn(RoomCanvas cv) {
        cv.marker(2, 2, RuinParts.center(cv), Kind.SPAWN, 0, "");
    }

    private static final Block STAIRS_UP = Block.of("prismarine_brick_stairs", "facing", "east");
    private static final Block STAIRS_DOWN = Block.of("prismarine_brick_stairs", "facing", "west");

    /** Start: the flooded grand stair, up to a balcony (goal) and down to the far gate. */
    static RoomCanvas floodedStair() {
        RoomCanvas cv = new RoomCanvas(31, 16, 15);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.sealedDoor(cv);
        RuinParts.gatedDoor(cv);
        // Stairs up (x 6..10), balcony (x 11..19, top at y 6), stairs down (x 20..24)
        for (int z = c - 3; z <= c + 3; z++) {
            for (int i = 0; i < 5; i++) {
                int up = 6 + i;
                cv.fill(up, 2, z, up, 1 + i, z, RuinParts.BRICKS);
                cv.set(up, 2 + i, z, STAIRS_UP);
                int down = 24 - i;
                cv.fill(down, 2, z, down, 1 + i, z, RuinParts.BRICKS);
                cv.set(down, 2 + i, z, STAIRS_DOWN);
            }
            cv.fill(11, 2, z, 19, 6, z, RuinParts.BRICKS);
            cv.set(11, 7, z, z == c ? GOLD : DARK);
            cv.set(19, 7, z, z == c ? GOLD : DARK);
        }
        // Railing posts along the balcony edges, lanterns on the posts
        for (int x = 11; x <= 19; x += 4) {
            cv.set(x, 7, c - 4, "prismarine_wall");
            cv.set(x, 8, c - 4, LANTERN);
            cv.set(x, 7, c + 4, "prismarine_wall");
            cv.set(x, 8, c + 4, LANTERN);
        }
        RuinParts.pillar(cv, 4, 2, 13, 0);
        RuinParts.pillar(cv, 4, 12, 13, 9);
        RuinParts.pillar(cv, 26, 2, 13, 7);
        RuinParts.pillar(cv, 26, 12, 13, 0);
        RuinParts.fallen(cv, 26, 11, 0, -1, 3);
        RuinParts.kelpBed(cv, 1, 1, 4, 3, 4, 5, 3, 6, 5, 4, 3, 5, 4, 6, 3, 5);
        RuinParts.kelpBed(cv, 26, 11, 29, 13, 5, 3, 6, 4, 5, 3, 4, 6, 5, 3, 4, 5);
        RuinParts.bell(cv, 15, c);
        spawn(cv);
        cv.marker(15, 8, c, Kind.GOAL, 0, "");
        return cv;
    }

    /** Puzzle: a long gallery with six glyph pillars in two rows under the old royal crests. */
    static RoomCanvas glyphGallery() {
        RoomCanvas cv = new RoomCanvas(27, 14, 17);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        int[] xs = {6, 13, 20};
        int n = 1;
        for (int x : xs) {
            for (int z : new int[] {4, 12}) {
                RuinParts.pillar(cv, x, z, 11, 0);
                for (int y = 3; y <= 10; y++) {
                    cv.set(x, y, z, y == 7 ? ROUGH : DARK);
                }
                cv.set(x, 11, z, CHISELED);
                cv.marker(x, 4, z, Kind.GLYPH, n++, "");
                RuinParts.pickle(cv, x, z + (z < c ? 1 : -1), 2);
            }
        }
        // Crests on both long walls
        RuinParts.muralZ(cv, 0, 4, 10, ".G...G...G.", "GDG.GDG.GDG", ".L...L...L.");
        RuinParts.muralZ(cv, cv.sz - 1, 4, 10, ".G...G...G.", "GDG.GDG.GDG", ".L...L...L.");
        // Runner down the middle
        for (int x = 1; x < cv.sx - 1; x++) {
            cv.set(x, 1, c, x % 4 == 2 ? GOLD : DARK);
        }
        RuinParts.kelpBed(cv, 1, 1, 3, 2, 4, 6, 5, 3, 5, 4);
        RuinParts.kelpBed(cv, 23, 14, 25, 15, 5, 3, 6, 4, 4, 5);
        RuinParts.bell(cv, 16, c);
        spawn(cv);
        return cv;
    }

    /** Course: a tall shaft, the rings climb up one side and come down the other. */
    static RoomCanvas ringShaft() {
        RoomCanvas cv = new RoomCanvas(25, 24, 17);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        int[][] rings = {{5, 6, 5}, {9, 12, 11}, {12, 18, 6}, {16, 12, 11}, {20, 6, c}};
        for (int i = 0; i < rings.length; i++) {
            ring(cv, rings[i][0], rings[i][1], rings[i][2]);
            cv.marker(rings[i][0], rings[i][1], rings[i][2], Kind.RING, i + 1, "");
        }
        // Broken spiral of ledges up the walls
        for (int y = 4; y <= 18; y += 3) {
            int x = 2 + (y * 3) % 18;
            cv.fill(x, y, 1, x + 2, y, 2, "prismarine_brick_slab", "type", "top");
            cv.fill(x, y, cv.sz - 3, x + 2, y, cv.sz - 2, "prismarine_brick_slab", "type", "top");
        }
        RuinParts.pillar(cv, 3, 3, 21, 0);
        RuinParts.pillar(cv, 21, 13, 21, 15);
        RuinParts.kelpBed(cv, 6, 6, 18, 10, 9, 0, 12, 7, 0, 10, 8, 0, 11, 6, 0, 9, 13);
        // Offset the breathing bell so the highest ring cannot block the ascent.
        RuinParts.bell(cv, 12, c + 3);
        spawn(cv);
        return cv;
    }

    /**
     * A 5x5 ring frame in the YZ plane (lanterns at the four midpoints) with a post to the floor.
     */
    private static void ring(RoomCanvas cv, int x, int cy, int cz) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dy), Math.abs(dz)) != 2) {
                    continue;
                }
                boolean corner = Math.abs(dy) == 2 && Math.abs(dz) == 2;
                boolean mid = dy == 0 || dz == 0;
                cv.set(x, cy + dy, cz + dz, corner ? DARK : mid ? LANTERN : RuinParts.BRICKS);
            }
        }
        for (int y = 2; y <= cy - 3; y++) {
            cv.set(x, y, cz, "prismarine_wall");
        }
    }

    /** Battle: the drowned guard barracks, bunk rows and weapon racks. */
    static RoomCanvas drownedBarracks() {
        RoomCanvas cv = new RoomCanvas(25, 14, 21);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        // Bunks along both walls: slab beds with barrel ends
        for (int x = 4; x <= 20; x += 4) {
            for (int z : new int[] {2, cv.sz - 3}) {
                cv.fill(x, 2, z, x + 1, 2, z, "dark_oak_slab", "type", "bottom");
                cv.set(x + 2, 2, z, "barrel", "facing", "up");
                cv.fill(x, 5, z, x + 1, 5, z, "dark_oak_slab", "type", "bottom");
                cv.set(x - 1, 2, z, "dark_oak_fence");
                cv.set(x - 1, 3, z, "dark_oak_fence");
                cv.set(x - 1, 4, z, "dark_oak_fence");
            }
        }
        // Weapon racks in the middle aisle
        for (int x = 6; x <= 18; x += 6) {
            cv.set(x, 2, c - 3, "lightning_rod");
            cv.set(x, 2, c + 3, "lightning_rod");
            cv.set(x, 2, c, "chiseled_stone_bricks");
            cv.set(x, 3, c, LANTERN);
        }
        RuinParts.collapse(cv, 15, 4, 18, 7);
        // Kelp in the far corners, clear of both doorways
        RuinParts.kelpBed(cv, 21, 1, 23, 3, 5, 4, 6, 3, 5, 4, 3, 6, 5);
        RuinParts.bell(cv, 12, c);
        cv.marker(8, 3, c - 5, Kind.MOB, 0, "drowned");
        cv.marker(8, 3, c + 5, Kind.MOB, 0, "drowned");
        cv.marker(16, 3, c - 5, Kind.MOB, 0, "drowned");
        cv.marker(16, 3, c + 5, Kind.MOB, 0, "drowned");
        cv.marker(12, 8, c - 3, Kind.MOB, 0, "guardian");
        cv.marker(12, 8, c + 3, Kind.MOB, 0, "guardian");
        spawn(cv);
        return cv;
    }

    /** Branch (easy): the royal treasure vault, gold heaps around a single chest. */
    static RoomCanvas treasureVault() {
        RoomCanvas cv = new RoomCanvas(19, 12, 15);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        int[][] heaps = {{4, 3}, {14, 3}, {4, 11}, {14, 11}, {9, 2}, {9, 12}};
        for (int[] h : heaps) {
            cv.set(h[0], 2, h[1], GOLD);
            cv.set(h[0] + 1, 2, h[1], "raw_gold_block");
            cv.set(h[0], 3, h[1], "gold_block");
            cv.set(h[0] - 1, 2, h[1], "barrel", "facing", "up");
        }
        cv.fill(8, 1, c - 1, 10, 1, c + 1, GOLD);
        cv.set(9, 2, c - 2, "prismarine_wall");
        cv.set(9, 3, c - 2, LANTERN);
        cv.set(9, 2, c + 2, "prismarine_wall");
        cv.set(9, 3, c + 2, LANTERN);
        RuinParts.muralX(cv, cv.sx - 1, c - 3, 9, "G.G.G.G", "GGGGGGG");
        RuinParts.bell(cv, 4, c);
        cv.marker(9, 2, c, Kind.CHEST, 0, "west");
        spawn(cv);
        return cv;
    }

    /** Branch (hard): the warden's crypt, sarcophagi and a lesser warden guarding a chest. */
    static RoomCanvas wardenCrypt() {
        RoomCanvas cv = new RoomCanvas(23, 14, 19);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        for (int x = 5; x <= 17; x += 6) {
            for (int z : new int[] {4, cv.sz - 5}) {
                cv.fill(x, 2, z - 1, x + 2, 2, z + 1, "polished_deepslate");
                cv.fill(x, 3, z - 1, x + 2, 3, z + 1, "polished_deepslate_slab", "type", "bottom");
                cv.set(x + 1, 3, z, "chiseled_deepslate");
            }
        }
        for (int x = 2; x < cv.sx - 1; x++) {
            cv.set(x, 1, c, x % 3 == 0 ? "deepslate_tiles" : "polished_deepslate");
        }
        cv.set(18, 2, c, CHISELED);
        cv.set(18, 3, c, "soul_lantern");
        RuinParts.pillar(cv, 3, 3, 11, 6);
        RuinParts.pillar(cv, 3, cv.sz - 4, 11, 0);
        RuinParts.pillar(cv, 19, 3, 11, 0);
        RuinParts.pillar(cv, 19, cv.sz - 4, 11, 8);
        RuinParts.bell(cv, 11, c);
        cv.marker(11, 6, c, Kind.ELITE, 0, "guardian");
        cv.marker(6, 6, c - 5, Kind.MOB, 0, "pufferfish");
        cv.marker(16, 6, c + 5, Kind.MOB, 0, "pufferfish");
        cv.marker(17, 2, c, Kind.CHEST, 0, "west");
        spawn(cv);
        return cv;
    }
}
