package wiki.creeper.harbor.boss.instance;

import java.util.LinkedHashMap;
import java.util.Map;

/** Local block offsets from the galleon anchor. Zero is deck height, the sea surface is -3. */
public final class RaidLayout {
    public record Cell(int x, int y, int z) {}

    private static final String DARK = "DARK_PRISMARINE";
    private static final String INK = "DEEPSLATE_TILES";
    private static final String TRIM = "WAXED_OXIDIZED_CUT_COPPER";
    private static final String STONE = "PRISMARINE_BRICKS";
    private static final String LIGHT = "SEA_LANTERN";
    private static final String GOLD = "GOLD_BLOCK";
    private static final String PEARL = "QUARTZ_BRICKS";
    private static final String BRASS = "WAXED_EXPOSED_CUT_COPPER";
    private static final String BLUE = "CYAN_STAINED_GLASS";
    private final Map<Cell, String> cells = new LinkedHashMap<>();

    private RaidLayout() {}

    /** Keep insertion order stable for paced world construction. */
    public static Map<Cell, String> blocks() {
        RaidLayout b = new RaidLayout();
        b.pier();
        b.crown();
        for (int sign : new int[] {-1, 1}) {
            b.beacon(19 * sign, -44, 23);
            b.beacon(40 * sign, -31, sign > 0 ? 11 : 14);
            b.arcade(sign);
        }
        return java.util.Collections.unmodifiableMap(b.cells);
    }

    /** Up to ten distinct boarding positions, all looking north at the crown. */
    public static Cell berth(int index) {
        int i = Math.floorMod(index, 10);
        return new Cell((i % 5 - 2) * 2, 1, 39 + 3 * (i / 5));
    }

    private void put(int x, int y, int z, String material) {
        cells.put(new Cell(x, y, z), material);
    }

    private void pier() {
        for (int x = -9; x <= 9; x++) {
            for (int z = 35; z <= 46; z++) {
                int d = Math.abs(x);
                int bevel = Math.max(0, 37 - z) + Math.max(0, z - 44);
                if (d + bevel > 9) continue;
                boolean edge = d + bevel == 9 || z == 35 || z == 46;
                String floor =
                        (d == 6 || z == 37 || z == 44)
                                ? BRASS
                                : d <= 5 ? "SPRUCE_PLANKS" : "WARPED_PLANKS";
                if (d <= 2 && (z == 37 + d || z == 41 + d)) floor = d == 0 ? LIGHT : GOLD;
                put(x, -1, z, edge ? INK : DARK);
                put(x, 0, z, edge ? TRIM : floor);
                if (edge) {
                    put(x, 1, z, (d % 4 == 0 && (z == 35 || z == 46)) ? LIGHT : DARK);
                    put(x, 2, z, BLUE);
                    put(x, -2, z, STONE);
                }
            }
        }
        for (int x : new int[] {-8, 8}) {
            for (int z : new int[] {36, 45}) {
                for (int y = -9; y <= 6; y++) {
                    put(x, y, z, y == 4 || y == 3 ? LIGHT : y == 2 || y == 5 ? GOLD : INK);
                }
                for (int i : new int[] {-1, 1}) {
                    put(x + i, 5, z, TRIM);
                    put(x, 5, z + i, TRIM);
                    put(x + i, 3, z, BLUE);
                    put(x, 3, z + i, BLUE);
                }
            }
        }
    }

    /** A double aureole and trident framed against the night sky. */
    private void crown() {
        for (int x = -18; x <= 18; x++) {
            int d = Math.abs(x);
            for (int y = -7; y <= 31; y++) {
                double r = Math.hypot(x, y - 14);
                if (y <= 1 && d <= 14 - Math.max(0, y + 2)) {
                    for (int z = -50; z <= -46; z++)
                        put(x, y, z, y == 1 ? TRIM : y == -1 ? GOLD : INK);
                }
                if (r >= 10.4 && r < 13.5) {
                    put(x, y, -49, INK);
                    put(x, y, -48, r > 12.6 || r < 11.2 ? BRASS : GOLD);
                    put(x, y, -47, r > 12.6 || r < 11.2 ? GOLD : DARK);
                    if (d == Math.abs(y - 14) || d == 0 || y == 14) put(x, y, -46, LIGHT);
                }
                if (r >= 8.7 && r < 9.85) put(x, y, -48, LIGHT);
                if ((d == 0 && y >= 1 && y <= 31)
                        || (d == 1 && y >= 26 && y <= 29)
                        || (d >= 1 && d <= 5 && y == 10 + d)
                        || (d == 5 && y >= 15 && y <= 21)
                        || ((d == 4 || d == 6) && y == 19)) {
                    put(x, y, -45, ((d == 0 && y == 14) || y == 31 || y == 21) ? LIGHT : GOLD);
                    put(x, y, -46, DARK);
                }
            }
        }
        for (int side : new int[] {-1, 1}) {
            for (int i = 0; i <= 16; i++) {
                int x = side * (20 + i);
                int z = -44 + Math.max(0, i - 5) / 2;
                int h = 9 - Math.abs(8 - i) / 2;
                for (int y = h - 1; y <= h + 1; y++) {
                    put(x, y, z, y == h - 1 ? GOLD : STONE);
                    put(x, y, z + 1, y == h ? TRIM : DARK);
                }
                if (i % 4 == 0) put(x, h + 2, z, LIGHT);
                if (i == 16 || i == 0) for (int y = -6; y <= h; y++) put(x, y, z, DARK);
            }
        }
    }

    /** Recessed lanterns, flared copper eaves and a tapered finial. */
    private void beacon(int x, int z, int h) {
        for (int y = -9; y <= h + 8; y++) {
            int radius =
                    y <= 0 || y == h || y == h - 6
                            ? 4
                            : y <= h - 7 ? 3 : y < h ? 2 : Math.max(0, 4 - (y - h));
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int d = Math.max(Math.abs(dx), Math.abs(dz));
                    if (Math.abs(dx) + Math.abs(dz) > radius + Math.max(0, radius - 2)) continue;
                    boolean rib = dx == 0 || dz == 0;
                    String mat;
                    if (y == h + 8) mat = LIGHT;
                    else if (y > h + 2) mat = y == h + 4 ? GOLD : DARK;
                    else if (y >= h) mat = y == h ? DARK : TRIM;
                    else if (y == h - 6 || y == 0) mat = BRASS;
                    else if (y > h - 6) mat = d == 0 || rib ? LIGHT : BLUE;
                    else if (y == h - 7 || y == 2 || y == h - 10) mat = GOLD;
                    else if (y < 1) mat = INK;
                    else mat = rib ? (y % 6 == 0 ? LIGHT : PEARL) : d >= 3 ? DARK : STONE;
                    put(x + dx, y, z + dz, mat);
                }
            }
        }
        for (int s : new int[] {-1, 1})
            for (int t : new int[] {-1, 1}) {
                for (int y = h - 6; y <= h + 1; y++)
                    put(x + 3 * s, y, z + 3 * t, y == h + 1 ? GOLD : INK);
            }
    }

    /** Broken sea walls, each with a different missing span. */
    private void arcade(int sign) {
        for (int i = 0; i <= 5; i++) {
            int z = -29 + i * 12;
            int x = sign * 41;
            int broken = sign > 0 ? 3 : 2;
            int top = i == broken ? 2 : i == 5 ? 6 : 11;
            for (int y = -8; y <= top; y++) {
                int radius = y <= 0 || y == top - 2 ? 2 : 1;
                for (int dx = -radius; dx <= radius; dx++)
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.abs(dx) + Math.abs(dz) > radius + 1) continue;
                        put(
                                x + dx,
                                y,
                                z + dz,
                                y == top
                                        ? LIGHT
                                        : y == top - 1 || y == 0
                                                ? BRASS
                                                : y <= 0 || y == top - 2
                                                        ? INK
                                                        : dz == 0 ? TRIM : STONE);
                    }
            }
            if (i == 5) continue;
            for (int k = 1; k <= 11; k++) {
                if ((i == broken && k < 9) || (i == broken - 1 && k > 3)) continue;
                int h = 8 - (int) Math.pow((k - 6) / 3.0, 2) - (i == 4 ? k / 3 : 0);
                put(x, h - 1, z + k, BRASS);
                put(x, h, z + k, STONE);
                put(x, h + 1, z + k, TRIM);
                put(x - sign, h, z + k, DARK);
                if (k == 6) put(x, h - 2, z + k, LIGHT);
            }
        }
    }
}
