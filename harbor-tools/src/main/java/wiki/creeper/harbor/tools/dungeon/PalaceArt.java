package wiki.creeper.harbor.tools.dungeon;

import static wiki.creeper.harbor.tools.dungeon.RuinParts.BRICKS;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.DARK;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.GOLD;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.LANTERN;

import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Architectural detail pass. Keep authored objectives, doorway widths and breathing bells intact.
 */
final class PalaceArt {
    private static final Block INK = Block.of("deepslate_tiles");
    private static final Block PEARL = Block.of("quartz_bricks");
    private static final Block JADE = Block.of("waxed_oxidized_cut_copper");
    private static final Block BRASS = Block.of("waxed_exposed_cut_copper");
    private static final Block AZURE = Block.of("blue_glazed_terracotta");
    private static final Block LAPIS = Block.of("lapis_block");
    private static final Block AMBER = Block.of("ochre_froglight");
    private static final Block VIOLET = Block.of("pearlescent_froglight");
    private static final Block GLASS = Block.of("cyan_stained_glass");
    private static final Block VINE = Block.of("warped_wart_block");

    private record Stonework(Block tile, Block trim, Block light) {}

    private PalaceArt() {}

    static void decorate(String room, RoomCanvas cv) {
        Stonework style =
                switch (room) {
                    case "glyph_hall", "glyph_gallery" -> new Stonework(LAPIS, GOLD, VIOLET);
                    case "current_hall", "ring_shaft" -> new Stonework(JADE, PEARL, LANTERN);
                    case "guardian_court", "drowned_barracks" -> new Stonework(DARK, BRASS, AMBER);
                    case "warden_crypt" ->
                            new Stonework(
                                    Block.of("polished_blackstone_bricks"),
                                    Block.of("amethyst_block"),
                                    VIOLET);
                    case "treasure_vault" -> new Stonework(BRASS, GOLD, AMBER);
                    case "throne_hall", "throne_room" -> new Stonework(LAPIS, GOLD, AMBER);
                    case "warden_cistern" -> new Stonework(DARK, JADE, LANTERN);
                    default -> new Stonework(DARK, JADE, LANTERN);
                };
        boolean pool = room.equals("throne_hall") || room.equals("warden_cistern");
        pavement(cv, style);
        galleries(cv, style, pool);
        portal(cv, style);
        if (pool) {
            sanctuary(cv, style, room.equals("throne_hall"));
        } else {
            relics(cv, room, style);
        }
    }

    /** A compass rose inset in the paving. Small luminous chevrons face the next room. */
    private static void pavement(RoomCanvas cv, Stonework s) {
        int cx = cv.sx / 2, c = cv.sz / 2;
        int radius = Math.min(6, c - 2);
        for (int x = 1; x < cv.sx - 1; x++)
            for (int z = 1; z < cv.sz - 1; z++) {
                int dx = Math.abs(x - cx), dz = Math.abs(z - c), d = dx + dz;
                Block tile = cv.get(x, 1, z);
                if (!tile.equals(BRICKS) && !tile.equals(DARK) && !tile.equals(RuinParts.SAND))
                    continue;
                if (d == radius + 1) tile = INK;
                if (d == radius) tile = dx == 0 || dz == 0 ? s.light : s.trim;
                if (d < radius) tile = dx == 0 || dz == 0 ? s.trim : d <= 2 ? s.light : s.tile;
                if (d == 0) tile = LANTERN;
                if (d > radius + 1 && dz < 3) {
                    tile = dz == 2 ? s.tile : DARK;
                    int dist = cv.sx - 1 - x;
                    if (dist % 5 == dz + 1) tile = dz == 0 ? LANTERN : s.trim;
                }
                if (z == 1 || z == cv.sz - 2) tile = x % 4 == 0 ? s.light : INK;
                cv.set(x, 1, z, tile);
            }
    }

    /** Recessed clerestory windows and stepped arch ribs. Keep the center line free. */
    private static void galleries(RoomCanvas cv, Stonework s, boolean pool) {
        int top = cv.sy - 2;
        for (int side : new int[] {1, -1}) {
            int wall = side == 1 ? 0 : cv.sz - 1;
            for (int x = 1; x < cv.sx - 1; x++) {
                int pitch = pool ? 10 : 6;
                int fromPillar =
                        Math.abs((x - cv.sx / 2 + pitch * 5 + pitch / 2) % pitch - pitch / 2);
                int ledge = pool ? 10 : 3;
                int arch = top - 1 - (pitch / 2 - fromPillar);
                for (int y = 2; y <= top; y++) {
                    Block old = cv.get(x, y, wall);
                    if (old.equals(GOLD)
                            || old.equals(LANTERN)
                            || old.name().endsWith("structure_block")) continue;
                    Block block;
                    if (y == ledge || y == top) block = INK;
                    else if (fromPillar == 0) block = y == ledge + 1 || y == arch ? s.trim : DARK;
                    else if (y == arch || y == ledge + 1) block = s.tile;
                    else if (y == arch - 1 && fromPillar == pitch / 2) block = s.light;
                    else if (y > ledge + 1 && y < arch)
                        block = fromPillar == pitch / 2 ? s.light : s.tile;
                    else block = y > arch ? INK : BRICKS;
                    cv.set(x, y, wall, block);
                    if (fromPillar == 0 || y == arch || y == ledge) {
                        Block trim =
                                fromPillar == 0 && y >= ledge && y < arch
                                        ? PEARL
                                        : y == arch ? s.trim : DARK;
                        detail(cv, x, y, wall + side, trim, pool);
                    } else if (y > ledge + 1 && y < arch && fromPillar == pitch / 2) {
                        detail(cv, x, y, wall + side, GLASS, pool);
                    }
                }
                if (fromPillar == 0) {
                    for (int inset = 2; inset <= Math.min(cv.sz / 2 - 3, pool ? 7 : 4); inset++) {
                        int y = top - Math.max(0, (pool ? 6 : 4) - inset);
                        for (int level = y; level <= top; level++) {
                            detail(
                                    cv,
                                    x,
                                    level,
                                    wall + side * inset,
                                    level == y ? s.trim : INK,
                                    pool);
                        }
                    }
                }
                for (int inset = 1; inset < cv.sz / 2; inset++) {
                    if (fromPillar == 0 || inset == 3)
                        cv.set(
                                x,
                                top + 1,
                                wall + side * inset,
                                fromPillar == 0 && inset == 3 ? s.light : s.tile);
                }
            }
        }
    }

    private static void detail(RoomCanvas cv, int x, int y, int z, Block block, boolean pool) {
        if (!cv.inside(x, y, z)) return;
        Block old = cv.get(x, y, z);
        if (old.equals(RoomCanvas.WATER) || (pool && old.equals(RoomCanvas.AIR)))
            cv.set(x, y, z, block);
    }

    /** A bright keystone under the royal crest marks the three-wide underwater exit. */
    private static void portal(RoomCanvas cv, Stonework s) {
        int x = cv.sx - 1, c = cv.sz / 2;
        if (!cv.get(x, 2, c).name().endsWith("structure_block")) return;
        for (int sign : new int[] {-1, 1}) {
            for (int y = 2; y <= 8; y++) {
                int d = y <= 5 ? 3 : 8 - y;
                cv.set(x, y, c + sign * d, y == 8 ? LANTERN : s.trim);
                detail(cv, x - 1, y, c + sign * d, y == 3 || y == 8 ? LANTERN : s.tile, false);
            }
            for (int j = 0; j < 3; j++) cv.set(x, 9, c + sign * j, j == 1 ? s.light : GOLD);
            cv.set(x, 5, c + sign * 2, LANTERN);
        }
    }

    /** Reinforce the room identity without adding colliders to the swimming course. */
    private static void relics(RoomCanvas cv, String room, Stonework s) {
        int cx = cv.sx / 2, c = cv.sz / 2;
        switch (room) {
            case "flooded_stair" -> {
                for (int x = 11; x <= 19; x++)
                    for (int z = c - 3; z <= c + 3; z++) {
                        cv.set(
                                x,
                                6,
                                z,
                                Math.abs(z - c) == 3
                                        ? GOLD
                                        : x == cx && z == c ? LANTERN : z == c ? LAPIS : DARK);
                    }
            }
            case "glyph_hall", "glyph_gallery" -> {
                for (int x = 1; x < cv.sx - 1; x++)
                    for (int z = 1; z < cv.sz - 1; z++) {
                        if (!cv.get(x, 4, z).name().endsWith("structure_block")) continue;
                        cv.set(x, 3, z, AZURE);
                        cv.set(x, 5, z, GOLD);
                        cv.set(x, 6, z, VIOLET);
                        cv.set(x, 8, z, LAPIS);
                        for (int dx = -1; dx <= 1; dx++)
                            for (int dz = -1; dz <= 1; dz++) {
                                if (Math.abs(dx) + Math.abs(dz) == 1)
                                    cv.set(x + dx, 1, z + dz, GOLD);
                            }
                    }
            }
            case "treasure_vault", "warden_crypt" -> {
                for (int dx : new int[] {-1, 1})
                    for (int dz : new int[] {-1, 1}) {
                        int x = cx + dx * 4, z = c + dz * (c - 3);
                        for (int y = 2; y <= 6; y++)
                            detail(cv, x, y, z, y == 5 ? s.light : y == 4 ? s.trim : s.tile, false);
                        for (int j = 1; j <= 3; j++)
                            detail(cv, x - dx * j, 6 + j, z, j == 3 ? s.light : s.trim, false);
                        detail(cv, cx, 9, z, s.light, false);
                    }
            }
            case "gate_hall", "drowned_barracks", "guardian_court", "throne_room" -> {
                for (int side : new int[] {1, -1}) {
                    int z = side == 1 ? 2 : cv.sz - 3;
                    for (int x = 4; x < cv.sx - 2; x += 6) {
                        int h = cv.sy - 3;
                        int length = 2 + Math.floorMod(7 * x + side, 4);
                        for (int i = 0; i <= length; i++)
                            detail(
                                    cv,
                                    x,
                                    h - i,
                                    z,
                                    i == length ? s.light : i == 0 ? s.trim : VINE,
                                    false);
                    }
                }
            }
            default -> {
                // Course rings get a brass halo. No change to the clearance of the openings.
                for (int x = 1; x < cv.sx - 1; x++)
                    for (int y = 3; y < cv.sy - 3; y++)
                        for (int z = 3; z < cv.sz - 3; z++) {
                            if (!cv.get(x, y, z).name().endsWith("structure_block")) continue;
                            if (!cv.get(x, y + 2, z).equals(LANTERN)
                                    || !cv.get(x, y - 2, z).equals(LANTERN)) continue;
                            for (int a : new int[] {-2, 2})
                                for (int b : new int[] {-2, 2}) {
                                    if (cv.get(x, y + a, z + b).equals(DARK))
                                        cv.set(x, y + a, z + b, GOLD);
                                }
                        }
            }
        }
    }

    /** Open boss pool with a raised sanctuary and a sculpted crown or portcullis. */
    private static void sanctuary(RoomCanvas cv, Stonework s, boolean throne) {
        int c = cv.sz / 2, wall = cv.sx - 1;
        int water = SunkenPalaceBosses.SURFACE;
        for (int x = 5; x <= 13; x++)
            for (int z = c - 6; z <= c + 6; z++) {
                int d = Math.abs(z - c);
                if (cv.get(x, water, z).name().endsWith("_planks")) {
                    if (d == 6 || x == 5 || x == 13)
                        cv.set(x, water, z, (d == 0 || x == 9) ? LANTERN : BRASS);
                    else if (d == 4 || x == 7 || x == 11) cv.set(x, water, z, "warped_planks");
                }
            }
        for (int sign : new int[] {-1, 1}) {
            for (int i = 0; i <= 11; i++) {
                int z = c + sign * i;
                int arch = cv.sy - 2 - i * i / 16;
                for (int y = water + 1; y <= cv.sy - 2; y++) {
                    if (i >= 10 || y >= arch) {
                        detail(cv, wall - 1, y, z, y == arch || i == 10 ? s.trim : INK, true);
                        if (i == 11 || y == arch)
                            detail(
                                    cv,
                                    wall - 2,
                                    y,
                                    z,
                                    y == arch || y % 5 == 0 ? s.light : s.tile,
                                    true);
                    } else if (!throne && i <= 7 && y < arch - 1) {
                        if (i % 2 == 0 || y == 13 || y == 16)
                            detail(cv, wall - 1, y, z, y == 16 ? GOLD : INK, true);
                        cv.set(wall, y, z, i % 2 == 1 && y % 4 == 2 ? LANTERN : JADE);
                    } else if (throne && i >= 3 && i <= 8 && y < arch) {
                        int h = (i == 4 ? 18 : i == 7 ? 19 : 12);
                        if (y <= h) {
                            detail(
                                    cv,
                                    wall - 2,
                                    y,
                                    z,
                                    y == h ? GOLD : i % 3 == 1 ? LAPIS : DARK,
                                    true);
                            if (y == h && i % 3 == 1) detail(cv, wall - 2, y + 1, z, AMBER, true);
                        }
                    }
                }
            }
            for (int x = 18; x <= cv.sx - 5; x += throne ? 8 : 10) {
                int z = sign == 1 ? 4 : cv.sz - 5;
                for (int y = water + 1; y <= cv.sy - 3; y++)
                    for (int off : new int[] {-1, 1}) {
                        detail(
                                cv,
                                x + off,
                                y,
                                z,
                                y == water + 1 || y == cv.sy - 4
                                        ? s.trim
                                        : y % 5 == 1 ? s.light : s.tile,
                                true);
                    }
                for (int i = 1; i <= 5; i++) {
                    int top = cv.sy - 2 - Math.max(0, 4 - i);
                    for (int y = top; y <= cv.sy - 2; y++)
                        for (int off : new int[] {-1, 1}) {
                            if (x + off * i < cv.sx - 1)
                                detail(cv, x + off * i, y, z, y == top ? s.trim : DARK, true);
                        }
                }
            }
        }
    }
}
