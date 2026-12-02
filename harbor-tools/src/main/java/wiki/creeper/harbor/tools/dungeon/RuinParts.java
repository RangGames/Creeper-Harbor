package wiki.creeper.harbor.tools.dungeon;

import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Building parts of the sunken palace: room shell, doorways, pillars, air bells, kelp. Layout rules
 * shared by every room: X runs along the dungeon (entry wall x = 0, exit wall x = sx - 1),
 * foundation y = 0, floor tiles y = 1 (players stand at y = 2), ceiling y = sy - 1, doorways 3 wide
 * and 4 tall centered on z = sz / 2 so rooms placed side by side line up.
 */
final class RuinParts {

    private RuinParts() {}

    static final Block DARK = Block.of("dark_prismarine");
    static final Block BRICKS = Block.of("prismarine_bricks");
    static final Block ROUGH = Block.of("prismarine");
    static final Block STONE = Block.of("stone_bricks");
    static final Block MOSSY = Block.of("mossy_stone_bricks");
    static final Block CRACKED = Block.of("cracked_stone_bricks");
    static final Block CHISELED = Block.of("chiseled_stone_bricks");
    static final Block LANTERN = Block.of("sea_lantern");
    static final Block GOLD = Block.of("gold_block");
    static final Block SAND = Block.of("sand");
    static final Block GLASS = Block.of("glass");

    /** Doorway half width (3 wide). */
    static final int DOOR_HALF = 1;

    /** Doorway rows y = 2..5. */
    static final int DOOR_TOP = 5;

    static int center(RoomCanvas cv) {
        return cv.sz / 2;
    }

    /**
     * Shell: foundation, gridded floor, walls with stone pilasters every 4 blocks, a rough
     * prismarine band with wall lights, a stone cornice, and a ceiling with dark beams and a line
     * of lanterns.
     */
    static void shell(RoomCanvas cv) {
        int band = Math.min(6, cv.sy - 4);
        int c = center(cv);
        for (int x = 0; x < cv.sx; x++) {
            for (int z = 0; z < cv.sz; z++) {
                cv.set(x, 0, z, DARK);
                boolean grid = x % 6 == 0 || z % 6 == 0;
                cv.set(x, 1, z, grid ? DARK : BRICKS);
                boolean beam = x % 4 == 0;
                boolean light = x % 8 == 4 && z == c;
                cv.set(x, cv.sy - 1, z, light ? LANTERN : beam ? DARK : BRICKS);
            }
        }
        for (int y = 1; y <= cv.sy - 2; y++) {
            for (int x = 0; x < cv.sx; x++) {
                wall(cv, x, y, 0, x, band);
                wall(cv, x, y, cv.sz - 1, x, band);
            }
            for (int z = 1; z < cv.sz - 1; z++) {
                wall(cv, 0, y, z, z, band);
                wall(cv, cv.sx - 1, y, z, z, band);
            }
        }
    }

    /** One wall cell; {@code along} is the coordinate running along that wall. */
    private static void wall(RoomCanvas cv, int x, int y, int z, int along, int band) {
        boolean pilaster = along % 4 == 0;
        Block b;
        if (pilaster) {
            b = y <= 2 ? MOSSY : y == cv.sy - 2 ? CHISELED : STONE;
        } else if (y == 1) {
            b = DARK;
        } else if (y == cv.sy - 2) {
            b = STONE;
        } else if (y == band) {
            b = along % 8 == 2 ? LANTERN : ROUGH;
        } else {
            b = BRICKS;
        }
        cv.set(x, y, z, b);
    }

    /** Opens a doorway in the wall at x with a chiseled frame and lintel. */
    static void door(RoomCanvas cv, int x) {
        int c = center(cv);
        for (int y = 2; y <= DOOR_TOP + 1; y++) {
            cv.set(x, y, c - DOOR_HALF - 1, CHISELED);
            cv.set(x, y, c + DOOR_HALF + 1, CHISELED);
        }
        for (int z = c - DOOR_HALF - 1; z <= c + DOOR_HALF + 1; z++) {
            cv.set(x, DOOR_TOP + 1, z, CHISELED);
        }
        cv.set(x, DOOR_TOP + 1, c, LANTERN);
        cv.fill(x, 2, c - DOOR_HALF, x, DOOR_TOP, c + DOOR_HALF, RoomCanvas.WATER);
    }

    /**
     * Exit doorway whose opening is filled with gate markers (closed until the room is cleared).
     */
    static void gatedDoor(RoomCanvas cv) {
        int x = cv.sx - 1;
        door(cv, x);
        int c = center(cv);
        for (int y = 2; y <= DOOR_TOP; y++) {
            for (int z = c - DOOR_HALF; z <= c + DOOR_HALF; z++) {
                cv.marker(x, y, z, Kind.GATE, 0, "");
            }
        }
    }

    /** The sealed palace door of the first room (decoration, aged copper leaves). */
    static void sealedDoor(RoomCanvas cv) {
        int c = center(cv);
        for (int y = 2; y <= 8; y++) {
            cv.set(0, y, c - 3, CHISELED);
            cv.set(0, y, c + 3, CHISELED);
        }
        for (int z = c - 3; z <= c + 3; z++) {
            cv.set(0, 8, z, CHISELED);
        }
        cv.set(0, 8, c, GOLD);
        for (int y = 2; y <= 7; y++) {
            for (int z = c - 2; z <= c + 2; z++) {
                cv.set(0, y, z, z == c ? "oxidized_cut_copper" : "oxidized_copper");
            }
        }
        cv.set(0, 4, c - 1, "oxidized_chiseled_copper");
        cv.set(0, 4, c + 1, "oxidized_chiseled_copper");
    }

    /**
     * Pillar: chiseled base, stone shaft (mossy at the foot), dark prismarine capital at {@code
     * top}. A pillar broken at {@code brokenAt} (0 = whole) ends in cracked bricks with a slab
     * chunk.
     */
    static void pillar(RoomCanvas cv, int x, int z, int top, int brokenAt) {
        cv.set(x, 1, z, DARK);
        cv.set(x, 2, z, CHISELED);
        int end = brokenAt > 0 ? brokenAt : top - 1;
        for (int y = 3; y <= end; y++) {
            cv.set(x, y, z, y <= 4 ? MOSSY : STONE);
        }
        if (brokenAt > 0) {
            cv.set(x, brokenAt, z, CRACKED);
            cv.set(x, brokenAt + 1, z, "stone_brick_slab", "type", "bottom");
        } else {
            cv.set(x, top, z, DARK);
        }
    }

    /** A fallen pillar segment lying on the floor from (x, z) in direction (dx, dz). */
    static void fallen(RoomCanvas cv, int x, int z, int dx, int dz, int length) {
        for (int i = 0; i < length; i++) {
            Block b = i == 0 ? CRACKED : i == length - 1 ? CHISELED : STONE;
            cv.set(x + dx * i, 2, z + dz * i, b);
        }
        // A slab of rubble beside the break.
        cv.set(x - dz, 2, z + dx, "stone_brick_slab", "type", "bottom");
    }

    /**
     * Air bell hanging from the ceiling: a 5x5 rim (glass windows) closed on top and open below,
     * with air in the 3x3 core so players can surface and breathe. The air marker sits in the water
     * just under the opening.
     */
    static void bell(RoomCanvas cv, int cx, int cz) {
        int top = cv.sy - 2;
        for (int y = top - 2; y <= top; y++) {
            for (int x = cx - 2; x <= cx + 2; x++) {
                for (int z = cz - 2; z <= cz + 2; z++) {
                    boolean rim = Math.abs(x - cx) == 2 || Math.abs(z - cz) == 2;
                    if (rim) {
                        boolean corner = Math.abs(x - cx) == 2 && Math.abs(z - cz) == 2;
                        cv.set(x, y, z, corner ? DARK : y == top - 1 ? GLASS : BRICKS);
                    } else if (y > top - 2) {
                        cv.set(x, y, z, RoomCanvas.AIR);
                    }
                }
            }
        }
        cv.set(cx, cv.sy - 1, cz, LANTERN);
        cv.marker(cx, top - 3, cz, Kind.AIR, 0, "");
    }

    /** Kelp on a sand cell, {@code height} blocks tall (top piece included). */
    static void kelp(RoomCanvas cv, int x, int z, int height) {
        cv.set(x, 1, z, SAND);
        int top = Math.min(cv.sy - 3, 2 + height - 1);
        for (int y = 2; y < top; y++) {
            cv.set(x, y, z, "kelp_plant");
        }
        cv.set(x, top, z, "kelp", "age", "20");
    }

    /** Seagrass on a sand cell. */
    static void grass(RoomCanvas cv, int x, int z) {
        cv.set(x, 1, z, SAND);
        cv.set(x, 2, z, "seagrass");
    }

    static void pickle(RoomCanvas cv, int x, int z, int count) {
        cv.set(x, 2, z, "sea_pickle", "pickles", String.valueOf(count));
    }

    /**
     * Kelp bed over a rectangle: heights repeat the given pattern across the bed (so the bed has a
     * deliberate wave shape), cells where the pattern is 0 get seagrass.
     */
    static void kelpBed(RoomCanvas cv, int x1, int z1, int x2, int z2, int... heights) {
        int i = 0;
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                int h = heights[i++ % heights.length];
                if (h > 0) {
                    kelp(cv, x, z, h);
                } else {
                    grass(cv, x, z);
                }
            }
        }
    }

    /** Rubble heap under a collapsed ceiling section (cracked ceiling above). */
    static void collapse(RoomCanvas cv, int x1, int z1, int x2, int z2) {
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                cv.set(x, cv.sy - 1, z, CRACKED);
            }
        }
        int mx = (x1 + x2) / 2;
        int mz = (z1 + z2) / 2;
        for (int x = x1 + 1; x <= x2 - 1; x++) {
            for (int z = z1 + 1; z <= z2 - 1; z++) {
                cv.set(x, 1, z, Block.of("gravel"));
                cv.set(x, 2, z, CRACKED);
            }
        }
        cv.set(mx, 3, mz, STONE);
        cv.set(mx + 1, 3, mz, "stone_brick_stairs", "facing", "west");
        cv.set(mx - 1, 3, mz, "stone_brick_stairs", "facing", "east");
        cv.set(mx, 4, mz, "stone_brick_slab", "type", "bottom");
    }

    /** Pixel art drawn into the wall plane z = wallZ, rows from top; see {@link #pixel}. */
    static void muralZ(RoomCanvas cv, int wallZ, int x0, int yTop, String... rows) {
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            for (int i = 0; i < row.length(); i++) {
                Block b = pixel(row.charAt(i));
                if (b != null) {
                    cv.set(x0 + i, yTop - r, wallZ, b);
                }
            }
        }
    }

    /** Pixel art drawn into the wall plane x = wallX, rows from top, columns along +Z. */
    static void muralX(RoomCanvas cv, int wallX, int z0, int yTop, String... rows) {
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            for (int i = 0; i < row.length(); i++) {
                Block b = pixel(row.charAt(i));
                if (b != null) {
                    cv.set(wallX, yTop - r, z0 + i, b);
                }
            }
        }
    }

    /** Mural palette: G gold, L lantern, D dark prismarine, R rough, B bricks, '.' leave as is. */
    static @org.jspecify.annotations.Nullable Block pixel(char ch) {
        return switch (ch) {
            case 'G' -> GOLD;
            case 'L' -> LANTERN;
            case 'D' -> DARK;
            case 'R' -> ROUGH;
            case 'B' -> BRICKS;
            case 'C' -> CHISELED;
            default -> null;
        };
    }
}
