package wiki.creeper.harbor.world.chart;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Nautical chart picture of a region (proposed style; the design docs only ask for a chart that
 * fills in as you sail). 128×128 RGB, the size of a map item. Pure Java, so the map renderer and
 * the harbor-tools chart-images generator draw the same picture.
 *
 * <ul>
 *   <li>Land from the survey ({@link ChartTerrain}) in sand tones by height, with a dark coastline
 *   <li>Water in four depth bands (shoal, shallow, mid, deep) with dotted white depth contours;
 *       unsurveyed water is drawn as mid depth
 *   <li>A dashed lat/long grid every 32 pixels, dotted outlines of the region's sub-areas, anchor
 *       marks for docks and square marks for stations
 *   <li>A neat line with a black/white scale border and a compass rose (top right)
 *   <li>Outside the region: plain hatched parchment
 * </ul>
 *
 * Every color is an exact map palette color (base color × map shade), so the canvas shows what the
 * generator writes. {@link Art#fixed} marks pixels shown even under fog (frame, rose, outside the
 * region); the renderer covers the rest with {@link #fog} until the cell is explored.
 */
public final class ChartArt {

    public static final int SIZE = ChartTerrain.SIZE;

    // Map palette colors (base × 255/220/180 shade)
    static final int SAND = rgb(247, 233, 163);
    static final int SAND_MID = rgb(213, 201, 140);
    static final int SAND_DARK = rgb(174, 164, 115);
    static final int WOOD_DARK = rgb(100, 84, 50);
    static final int SHOAL = rgb(79, 188, 183);
    static final int SHALLOW = rgb(102, 153, 216);
    static final int MID = rgb(88, 132, 186);
    static final int DEEP = rgb(72, 108, 152);
    static final int ABYSS = rgb(54, 81, 114);
    static final int WHITE = rgb(255, 252, 245);
    static final int BLACK = rgb(25, 25, 25);
    static final int RED = rgb(153, 51, 51);
    static final int FOG = rgb(180, 152, 138);
    static final int FOG_HATCH = rgb(147, 124, 113);

    /** Picture and the pixels that stay visible under fog. Immutable. */
    public static final class Art {

        private final int[] rgb;
        private final boolean[] fixed;

        Art(int[] rgb, boolean[] fixed) {
            this.rgb = rgb;
            this.fixed = fixed;
        }

        public int at(int px, int py) {
            return rgb[py * SIZE + px];
        }

        public boolean isFixed(int px, int py) {
            return fixed[py * SIZE + px];
        }

        /** Copy of the pixels, row-major RGB. */
        public int[] rgb() {
            return rgb.clone();
        }

        boolean visible(ChartMask mask, ChartBits bits, int x, int y) {
            return isFixed(x, y) || bits.has(cell(mask, x, y));
        }

        /** A transfer preview must never include terrain hidden from this player. */
        int[] preview(ChartMask mask, ChartBits bits) {
            int[] pixels = rgb();
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    if (!visible(mask, bits, x, y)) pixels[y * SIZE + x] = fog(x, y);
                }
            }
            return pixels;
        }

        /** Same fog rule with other pixels (hand-painted override). */
        public Art withPixels(int[] pixels) {
            int[] copy = new int[SIZE * SIZE];
            for (int i = 0; i < copy.length; i++) {
                copy[i] = pixels[i] & 0xFFFFFF;
            }
            return new Art(copy, fixed);
        }
    }

    private ChartArt() {}

    /** Fog over unexplored cells: parchment with a diagonal hatch. */
    public static int fog(int px, int py) {
        return (px + py) % 4 == 0 ? FOG_HATCH : FOG;
    }

    public static Art render(WorldIndex.Entry region, @Nullable ChartTerrain terrain) {
        ChartMask mask = region.mask();
        ChartTerrain t = terrain != null && terrain.matches(mask) ? terrain : null;
        int[] out = new int[SIZE * SIZE];
        boolean[] fixed = new boolean[SIZE * SIZE];
        boolean[] inside = new boolean[SIZE * SIZE];
        int[] band = new int[SIZE * SIZE];
        boolean[] land = new boolean[SIZE * SIZE];
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                int i = py * SIZE + px;
                inside[i] = mask.size() > 0 && mask.navigable(cell(mask, px, py));
                byte kind = t == null ? ChartTerrain.UNKNOWN : t.kind(px, py);
                land[i] = kind == ChartTerrain.LAND;
                if (land[i]) {
                    int h = t == null ? 0 : t.value(px, py);
                    out[i] = h < 3 ? SAND : h < 12 ? SAND_MID : SAND_DARK;
                    band[i] = -1;
                } else {
                    int d = kind == ChartTerrain.WATER && t != null ? t.value(px, py) : 10;
                    band[i] = d <= 2 ? 0 : d <= 6 ? 1 : d <= 14 ? 2 : d <= 30 ? 3 : 4;
                    out[i] = new int[] {SHOAL, SHALLOW, MID, DEEP, ABYSS}[band[i]];
                }
            }
        }
        // Coastline and depth contours
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                int i = py * SIZE + px;
                if (land[i]) {
                    if (touchesWater(land, px, py)) {
                        out[i] = WOOD_DARK;
                    }
                } else if (contour(band, land, px, py) && (px + py) % 2 == 0) {
                    out[i] = WHITE;
                }
            }
        }
        grid(out, land);
        for (WorldIndex.AreaShape area : region.areas()) {
            areaOutline(out, land, mask, area);
        }
        for (RegionExt.Dock dock : region.ext().docks()) {
            mark(out, mask, dock.at(), ANCHOR);
        }
        for (RegionExt.Station station : region.ext().stations()) {
            mark(out, mask, station.at(), SQUARE);
        }
        for (int i = 0; i < out.length; i++) {
            if (!inside[i]) {
                int px = i % SIZE;
                int py = i / SIZE;
                out[i] = (px - py + SIZE) % 4 == 0 ? SAND_DARK : SAND_MID;
                fixed[i] = true;
            }
        }
        frame(out, fixed);
        rose(out, fixed, SIZE - 16, 15);
        return new Art(out, fixed);
    }

    /** Mask cell of a map pixel (same mapping as the map renderer). */
    public static int cell(ChartMask mask, int px, int py) {
        int cx = mask.originX() + px * mask.width() / SIZE;
        int cz = mask.originZ() + py * mask.depth() / SIZE;
        return mask.cell(cx, cz);
    }

    private static boolean touchesWater(boolean[] land, int px, int py) {
        int[][] n = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : n) {
            int x = px + d[0];
            int y = py + d[1];
            if (x >= 0 && y >= 0 && x < SIZE && y < SIZE && !land[y * SIZE + x]) {
                return true;
            }
        }
        return false;
    }

    /** A water pixel on the deeper side of a band change (right or down neighbor). */
    private static boolean contour(int[] band, boolean[] land, int px, int py) {
        int b = band[py * SIZE + px];
        if (px + 1 < SIZE && !land[py * SIZE + px + 1] && band[py * SIZE + px + 1] < b) {
            return true;
        }
        if (py + 1 < SIZE && !land[(py + 1) * SIZE + px] && band[(py + 1) * SIZE + px] < b) {
            return true;
        }
        if (px > 0 && !land[py * SIZE + px - 1] && band[py * SIZE + px - 1] < b) {
            return true;
        }
        return py > 0 && !land[(py - 1) * SIZE + px] && band[(py - 1) * SIZE + px] < b;
    }

    /** Dashed lat/long lines over water every 32 pixels. */
    private static void grid(int[] out, boolean[] land) {
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                int i = py * SIZE + px;
                boolean line = (px % 32 == 0 || py % 32 == 0) && (px + py) % 3 != 0;
                if (line && !land[i] && out[i] != WHITE) {
                    out[i] = out[i] == ABYSS || out[i] == DEEP ? ABYSS : DEEP;
                }
            }
        }
    }

    /** Dotted outline of a sub-area. */
    private static void areaOutline(
            int[] out, boolean[] land, ChartMask mask, WorldIndex.AreaShape area) {
        boolean[] in = new boolean[SIZE * SIZE];
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                in[py * SIZE + px] =
                        area.polygon()
                                .contains(
                                        ChartTerrain.blockX(mask, px) + 0.5,
                                        ChartTerrain.blockZ(mask, py) + 0.5);
            }
        }
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                int i = py * SIZE + px;
                if (!in[i] || land[i] || (px + py) % 2 != 0) {
                    continue;
                }
                boolean edge =
                        px == 0
                                || py == 0
                                || px == SIZE - 1
                                || py == SIZE - 1
                                || !in[i - 1]
                                || !in[i + 1]
                                || !in[i - SIZE]
                                || !in[i + SIZE];
                if (edge) {
                    out[i] = WHITE;
                }
            }
        }
    }

    private static final String[] ANCHOR = {
        "..#..", //
        ".###.", //
        "..#..", //
        "#.#.#", //
        ".###."
    };

    private static final String[] SQUARE = {
        "###", //
        "#.#", //
        "###"
    };

    /** Black glyph with a white halo at a world point. */
    private static void mark(int[] out, ChartMask mask, RegionExt.Point at, String[] glyph) {
        double w = mask.width() * 16.0;
        double d = mask.depth() * 16.0;
        if (w <= 0 || d <= 0) {
            return;
        }
        int cx = (int) Math.floor((at.x() - mask.originX() * 16.0) / w * SIZE);
        int cy = (int) Math.floor((at.z() - mask.originZ() * 16.0) / d * SIZE);
        int h = glyph.length;
        int gw = glyph[0].length();
        int x0 = cx - gw / 2;
        int y0 = cy - h / 2;
        for (int gy = -1; gy <= h; gy++) {
            for (int gx = -1; gx <= gw; gx++) {
                boolean ink =
                        gy >= 0 && gy < h && gx >= 0 && gx < gw && glyph[gy].charAt(gx) == '#';
                set(out, x0 + gx, y0 + gy, ink ? BLACK : WHITE, ink || near(glyph, gx, gy));
            }
        }
    }

    private static boolean near(String[] glyph, int gx, int gy) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int x = gx + dx;
                int y = gy + dy;
                if (y >= 0 && y < glyph.length && x >= 0 && x < glyph[y].length()) {
                    if (glyph[y].charAt(x) == '#') {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void set(int[] out, int x, int y, int color, boolean draw) {
        if (draw && x >= 2 && y >= 2 && x < SIZE - 2 && y < SIZE - 2) {
            out[y * SIZE + x] = color;
        }
    }

    /** Neat line: dark outer line, then an alternating black/white scale border. */
    private static void frame(int[] out, boolean[] fixed) {
        for (int i = 0; i < SIZE; i++) {
            for (int[] p : new int[][] {{i, 0}, {i, SIZE - 1}, {0, i}, {SIZE - 1, i}}) {
                out[p[1] * SIZE + p[0]] = WOOD_DARK;
                fixed[p[1] * SIZE + p[0]] = true;
            }
            int scale = (i / 8) % 2 == 0 ? BLACK : WHITE;
            if (i >= 1 && i <= SIZE - 2) {
                for (int[] p : new int[][] {{i, 1}, {i, SIZE - 2}, {1, i}, {SIZE - 2, i}}) {
                    out[p[1] * SIZE + p[0]] = scale;
                    fixed[p[1] * SIZE + p[0]] = true;
                }
            }
        }
    }

    /** Compass rose: dotted ring, north arm red, the others black, white center. */
    private static void rose(int[] out, boolean[] fixed, int cx, int cy) {
        int r = 8;
        for (int y = -r; y <= r; y++) {
            for (int x = -r; x <= r; x++) {
                double dist = Math.sqrt(x * x + y * y);
                int color = -1;
                if (Math.abs(dist - 6.5) < 0.5 && (x + y) % 2 == 0) {
                    color = BLACK;
                }
                int ax = Math.abs(x);
                int ay = Math.abs(y);
                // Four arms tapering to a point
                if ((x == 0 || (ax == 1 && ay < r - 4)) && ay <= r) {
                    color = y < 0 ? RED : BLACK;
                }
                if ((y == 0 || (ay == 1 && ax < r - 4)) && ax <= r - 1) {
                    color = BLACK;
                }
                if (ax <= 1 && ay <= 1) {
                    color = WHITE;
                }
                if (color != -1) {
                    out[(cy + y) * SIZE + cx + x] = color;
                    fixed[(cy + y) * SIZE + cx + x] = true;
                }
            }
        }
        // "N" tick above the north point
        out[(cy - r - 2) * SIZE + cx] = RED;
        fixed[(cy - r - 2) * SIZE + cx] = true;
    }

    private static int rgb(int r, int g, int b) {
        return (r << 16) | (g << 8) | b;
    }
}
