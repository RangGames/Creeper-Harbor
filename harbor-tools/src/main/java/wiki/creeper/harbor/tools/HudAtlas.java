package wiki.creeper.harbor.tools;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Generates the HUD glyph atlas of the shared shader post effect ({@code
 * textures/effect/fx_hud.png}, sampler {@code Hud} of {@code harbor:fx}). Every glyph is an angular
 * stroke font (polylines on a 4 × 6 grid) stored as a distance field to the stroke skeleton, so the
 * shader picks the weight, outline and glow at any size ({@code harbor:fx_hud.glsl}).
 *
 * <p>Layout: {@link #COLS} × {@link #ROWS} cells of {@link #CELL} pixels. Channel value = {@code 1
 * - distance / RANGE} (distance in cell units, 1 on the skeleton, 0 at RANGE or farther), the same
 * in R, G and B, alpha opaque. Glyph indices: digits 0..9, then {@link #SYMBOLS}, then A..Z from
 * {@link #LETTERS} (mirrored as constants in the shader include, checked by a test).
 *
 * <p>Regenerate with {@code ./gradlew hudAtlas} after changing a glyph.
 */
public final class HudAtlas {

    public static final int CELL = 64;
    public static final int COLS = 16;
    public static final int ROWS = 4;
    public static final int WIDTH = CELL * COLS;
    public static final int HEIGHT = CELL * ROWS;

    /** Distance range encoded in a channel (cell units). */
    public static final double RANGE = 0.18;

    /** Glyph box inside a cell (cell units): grid x 0..4 → BOX_X0.., grid y 0..6 → BOX_Y0... */
    static final double BOX_X0 = 0.28;

    static final double BOX_Y0 = 0.14;
    static final double GRID = 0.11;
    static final double GRID_Y = 0.12;

    /** Symbols after the digits, in index order. */
    public static final String SYMBOLS = "%x/:.+-!";

    /** First letter glyph (A). */
    public static final int LETTERS = 10 + SYMBOLS.length();

    private static final double[][][] DIGITS = {
        // 0
        {{1, 0, 3, 0, 4, 1, 4, 5, 3, 6, 1, 6, 0, 5, 0, 1, 1, 0}, {1.4, 1.6, 2.6, 4.4}},
        // 1
        {{1, 4.8, 2.2, 6, 2.2, 0}, {1, 0, 3.4, 0}},
        // 2
        {{0, 5, 1, 6, 3, 6, 4, 5, 4, 4, 0, 0, 4, 0}},
        // 3
        {{0, 6, 4, 6, 2, 3.6, 3, 3.6, 4, 2.6, 4, 1, 3, 0, 1, 0, 0, 1}},
        // 4
        {{3, 0, 3, 6, 0, 2, 4, 2}},
        // 5
        {{4, 6, 0, 6, 0, 3.6, 3, 3.6, 4, 2.6, 4, 1, 3, 0, 0, 0}},
        // 6
        {{3.6, 6, 1, 6, 0, 5, 0, 1, 1, 0, 3, 0, 4, 1, 4, 2.6, 3, 3.6, 0, 3.6}},
        // 7
        {{0, 6, 4, 6, 4, 5, 1.6, 0}},
        // 8
        {
            {1, 3.2, 0, 4.2, 0, 5, 1, 6, 3, 6, 4, 5, 4, 4.2, 3, 3.2, 1, 3.2},
            {1, 3.2, 0, 2.2, 0, 1, 1, 0, 3, 0, 4, 1, 4, 2.2, 3, 3.2}
        },
        // 9
        {{0.4, 0, 3, 0, 4, 1, 4, 5, 3, 6, 1, 6, 0, 5, 0, 3.4, 1, 2.4, 4, 2.4}},
    };

    private static final double[][][] SYMBOL_STROKES = {
        // %
        {
            {0, 0, 4, 6},
            {0, 6, 1.3, 6, 1.3, 4.6, 0, 4.6, 0, 6},
            {2.7, 1.4, 4, 1.4, 4, 0, 2.7, 0, 2.7, 1.4}
        },
        // x (multiplication sign, lower case height)
        {{0.6, 0.6, 3.4, 3.6}, {0.6, 3.6, 3.4, 0.6}},
        // /
        {{0.6, 0, 3.4, 6}},
        // :
        {{2, 0.8, 2, 1.2}, {2, 3.8, 2, 4.2}},
        // .
        {{2, 0, 2, 0.3}},
        // +
        {{2, 1, 2, 5}, {0, 3, 4, 3}},
        // -
        {{0.6, 3, 3.4, 3}},
        // !
        {{2, 6, 2, 2.2}, {2, 0, 2, 0.3}},
    };

    private static final double[][][] LETTER_STROKES = {
        // A
        {{0, 0, 0, 4, 2, 6, 4, 4, 4, 0}, {0, 2.6, 4, 2.6}},
        // B
        {{0, 0, 0, 6, 3, 6, 4, 5, 4, 4.1, 3, 3.1, 0, 3.1}, {3, 3.1, 4, 2.1, 4, 1, 3, 0, 0, 0}},
        // C
        {{4, 5, 3, 6, 1, 6, 0, 5, 0, 1, 1, 0, 3, 0, 4, 1}},
        // D
        {{0, 0, 0, 6, 2.6, 6, 4, 4.6, 4, 1.4, 2.6, 0, 0, 0}},
        // E
        {{4, 6, 0, 6, 0, 0, 4, 0}, {0, 3.1, 3, 3.1}},
        // F
        {{4, 6, 0, 6, 0, 0}, {0, 3.1, 3, 3.1}},
        // G
        {{4, 5, 3, 6, 1, 6, 0, 5, 0, 1, 1, 0, 3, 0, 4, 1, 4, 3, 2.2, 3}},
        // H
        {{0, 0, 0, 6}, {4, 0, 4, 6}, {0, 3.1, 4, 3.1}},
        // I
        {{2, 0, 2, 6}, {1, 0, 3, 0}, {1, 6, 3, 6}},
        // J
        {{4, 6, 4, 1, 3, 0, 1, 0, 0, 1}},
        // K
        {{0, 0, 0, 6}, {4, 6, 0, 2.4}, {1.5, 3.6, 4, 0}},
        // L
        {{0, 6, 0, 0, 4, 0}},
        // M
        {{0, 0, 0, 6, 2, 3.4, 4, 6, 4, 0}},
        // N
        {{0, 0, 0, 6, 4, 0, 4, 6}},
        // O
        {{1, 0, 3, 0, 4, 1, 4, 5, 3, 6, 1, 6, 0, 5, 0, 1, 1, 0}},
        // P
        {{0, 0, 0, 6, 3, 6, 4, 5, 4, 3.6, 3, 2.6, 0, 2.6}},
        // Q
        {{1, 0, 3, 0, 4, 1, 4, 5, 3, 6, 1, 6, 0, 5, 0, 1, 1, 0}, {2.4, 1.6, 4, -0.2}},
        // R
        {{0, 0, 0, 6, 3, 6, 4, 5, 4, 3.6, 3, 2.6, 0, 2.6}, {2, 2.6, 4, 0}},
        // S
        {{4, 5, 3, 6, 1, 6, 0, 5, 0, 4.1, 1, 3.1, 3, 3.1, 4, 2.1, 4, 1, 3, 0, 1, 0, 0, 1}},
        // T
        {{0, 6, 4, 6}, {2, 6, 2, 0}},
        // U
        {{0, 6, 0, 1, 1, 0, 3, 0, 4, 1, 4, 6}},
        // V
        {{0, 6, 2, 0, 4, 6}},
        // W
        {{0, 6, 0.9, 0, 2, 3.6, 3.1, 0, 4, 6}},
        // X
        {{0, 6, 4, 0}, {0, 0, 4, 6}},
        // Y
        {{0, 6, 2, 3}, {4, 6, 2, 3, 2, 0}},
        // Z
        {{0, 6, 4, 6, 0, 0, 4, 0}},
    };

    private HudAtlas() {}

    /** Glyph index of a character (digits, {@link #SYMBOLS}, A..Z), or -1. */
    public static int index(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        int s = SYMBOLS.indexOf(c);
        if (s >= 0) {
            return 10 + s;
        }
        if (c >= 'A' && c <= 'Z') {
            return LETTERS + (c - 'A');
        }
        return -1;
    }

    /** Glyph count (all must fit the atlas). */
    public static int glyphCount() {
        return LETTERS + LETTER_STROKES.length;
    }

    private static double[][] strokes(int glyph) {
        if (glyph < 10) {
            return DIGITS[glyph];
        }
        if (glyph < LETTERS) {
            return SYMBOL_STROKES[glyph - 10];
        }
        return LETTER_STROKES[glyph - LETTERS];
    }

    /** Renders the atlas. */
    public static BufferedImage render() {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        int count = glyphCount();
        if (count > COLS * ROWS) {
            throw new IllegalStateException("too many glyphs: " + count);
        }
        for (int py = 0; py < HEIGHT; py++) {
            for (int px = 0; px < WIDTH; px++) {
                int glyph = (py / CELL) * COLS + px / CELL;
                int v = 0;
                if (glyph < count) {
                    // Cell units, y up (row top = 1)
                    double u = ((px % CELL) + 0.5) / CELL;
                    double w = 1.0 - ((py % CELL) + 0.5) / CELL;
                    double d = distance(strokes(glyph), u, w);
                    double t = Math.clamp(1.0 - d / RANGE, 0.0, 1.0);
                    v = (int) Math.round(t * 255);
                }
                img.setRGB(px, py, 0xFF000000 | (v << 16) | (v << 8) | v);
            }
        }
        return img;
    }

    private static double distance(double[][] strokes, double u, double w) {
        double best = Double.MAX_VALUE;
        for (double[] line : strokes) {
            for (int i = 0; i + 3 < line.length; i += 2) {
                double ax = BOX_X0 + line[i] * GRID;
                double ay = BOX_Y0 + line[i + 1] * GRID_Y;
                double bx = BOX_X0 + line[i + 2] * GRID;
                double by = BOX_Y0 + line[i + 3] * GRID_Y;
                best = Math.min(best, segment(u, w, ax, ay, bx, by));
            }
        }
        return best;
    }

    private static double segment(
            double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 <= 0 ? 0 : Math.clamp(((px - ax) * dx + (py - ay) * dy) / len2, 0.0, 1.0);
        double ex = px - (ax + dx * t);
        double ey = py - (ay + dy * t);
        return Math.sqrt(ex * ex + ey * ey);
    }

    /** Writes the atlas PNG. */
    public static void write(Path out) throws IOException {
        Path parent = out.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (!ImageIO.write(render(), "png", out.toFile())) {
            throw new IOException("no PNG writer");
        }
    }
}
