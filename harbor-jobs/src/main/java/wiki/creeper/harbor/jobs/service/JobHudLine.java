package wiki.creeper.harbor.jobs.service;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/**
 * The HUD's EXP line ("EXP 98% (1234/1234)") in the pack's {@code harbor:hud} font (proposed, the
 * MINI font of the HUD design): big glyphs one texel per GUI pixel, small ones half a GUI pixel.
 *
 * <p>The line is a boss bar title that text.vsh moves to the bottom left by its colours (big {@link
 * #BIG}, small {@link #SMALL}). Negative spaces at the end make the title zero wide, so the client
 * starts it exactly at the screen centre and the shader knows where every glyph is.
 *
 * <p>Advances follow the client's bitmap rule ({@code (int) (0.5 + width * scale) + 1}): big glyphs
 * are 5 wide (advance 6, the design's pitch). Small digits are 5 texels at half scale (advance 4,
 * the design has 3), "(" and ")" 2 (advance 2, design 1.5), "/" 4 with a blank first column
 * (advance 3, design 2.5): each small glyph is followed by a negative space that makes up the
 * difference.
 */
final class JobHudLine {

    static final Key FONT = Key.key("harbor", "hud");
    static final TextColor BIG = TextColor.color(0xFEFDFE);
    static final TextColor SMALL = TextColor.color(0xFEFDFC);
    static final TextColor AIR = TextColor.color(0xFEFDFA);

    /** Air timer frames (hud_air.png): 0 = no air left, the last = full. */
    static final int AIR_FRAMES = 37;

    private static final char AIR_FIRST = '\ue140';
    private static final int AIR_ADVANCE = 15; // 14 wide

    private static final char HALF_BACK = '';
    private static final char ONE_BACK = '';
    private static final char GAP = ''; // 1.5 between the big and the small part
    private static final char SMALL_ZERO = '';
    private static final char SMALL_OPEN = '';
    private static final char SMALL_CLOSE = '';
    private static final char SMALL_SLASH = '';

    private JobHudLine() {}

    /**
     * The line for {@code exp} of {@code need} toward the next level, without the numbers when
     * {@code need <= 0}: "EXP 100%" at the level cap ({@code capped}), "EXP 0%" on a level that
     * needs no EXP (Lv1, which the first EXP gained leaves).
     */
    static Component of(long exp, long need, boolean capped) {
        boolean full = need <= 0;
        int percent = full ? (capped ? 100 : 0) : Math.clamp(exp * 100 / need, 0, 100);
        String big = "EXP " + percent + "%";
        // EXP 6 + 6 + 6, space 1, digits 6 each, % 6
        double width = 6 * 3 + 1 + 6 * (big.length() - 4);
        StringBuilder small = new StringBuilder();
        if (!full) {
            small.append(GAP);
            width += 1.5;
            small.append(SMALL_OPEN).append(HALF_BACK);
            width += 1.5;
            width += digits(small, Math.max(0, exp));
            small.append(SMALL_SLASH).append(HALF_BACK);
            width += 2.5;
            width += digits(small, need);
            small.append(SMALL_CLOSE);
            width += 2;
        }
        small.append(back(width));
        return Component.text()
                .append(Component.text(big, BIG).font(FONT))
                .append(Component.text(small.toString(), SMALL).font(FONT))
                .build();
    }

    /**
     * Air timer frame {@code frame} followed by negative space, so it takes no width and the line
     * after it still starts at the title start (text.vsh moves the icon onto the crosshair).
     */
    static Component air(int frame) {
        char glyph = (char) (AIR_FIRST + Math.clamp(frame, 0, AIR_FRAMES - 1));
        return Component.text(glyph + back(AIR_ADVANCE), AIR).font(FONT);
    }

    private static double digits(StringBuilder out, long value) {
        String s = Long.toString(value);
        for (int i = 0; i < s.length(); i++) {
            out.append((char) (SMALL_ZERO + (s.charAt(i) - '0'))).append(ONE_BACK);
        }
        return 3.0 * s.length();
    }

    /** Negative spaces adding up to {@code -width} (a multiple of 0.5). */
    static String back(double width) {
        StringBuilder out = new StringBuilder();
        long halves = Math.round(width * 2);
        if (halves % 2 != 0) {
            out.append(HALF_BACK);
        }
        long whole = halves / 2;
        // .. = -1, -2, ... -256
        for (int bit = 8; bit >= 0; bit--) {
            long step = 1L << bit;
            while (whole >= step) {
                out.append((char) (ONE_BACK + bit));
                whole -= step;
            }
        }
        return out.toString();
    }
}
