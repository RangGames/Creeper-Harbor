package wiki.creeper.harbor.jobs.service;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import wiki.creeper.harbor.core.api.GlyphText;

/**
 * The HUD's EXP line ("EXP 98% (1234/1234)"): "EXP 98%" in the default font (Pretendard) and the
 * numbers in the pack font {@code harbor:small} (Pretendard at 12 px).
 *
 * <p>The line is a boss bar title that text.vsh moves to the bottom left by its colour ({@link
 * #SMALL}, which lands the Pretendard baseline where the old pixel glyphs ended). Negative spaces
 * of the {@code harbor:hud} font at the end make the title zero wide, so the client starts it
 * exactly at the screen centre and the shader knows where the line starts. Widths come from {@link
 * GlyphText} (multiples of 0.5).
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

    private static final char HALF_BACK = '\ue120';
    private static final char ONE_BACK = '\ue121';

    private JobHudLine() {}

    static final int FLASH_FRAMES = 10;

    static boolean hasBadge(int level) {
        return level > 0 && level < 100;
    }

    static Component badge(int level, int frame) {
        if (!hasBadge(level)) return Component.empty();
        int stage =
                switch (frame) {
                    case 1, 2 -> 1;
                    case 3 -> 2;
                    case 4, 5, 6 -> 3;
                    default -> 0;
                };
        char digit = (char) (0xe400 + stage * 100 + level);
        char triple = (char) (0xe600 + stage * 100 + level);
        String reset = back(27);
        Component number =
                Component.text(digit + reset, TextColor.color(0xFEFDF6))
                        .font(FONT)
                        .append(
                                Component.text(triple + reset, TextColor.color(0xFEFDF2))
                                        .font(FONT));
        if (frame <= 0 || frame > FLASH_FRAMES) return number;
        char burst = (char) (0xe590 + frame);
        return Component.text((burst + back(53)), TextColor.color(0xFEFDF4))
                .font(FONT)
                .append(number);
    }

    /**
     * The line for {@code exp} of {@code need} toward the next level, without the numbers when
     * {@code need <= 0}: "EXP 100%" at the level cap ({@code capped}), "EXP 0%" on a level that
     * needs no EXP (Lv1, which the first EXP gained leaves).
     */
    static Component of(long exp, long need, boolean capped) {
        boolean full = need <= 0;
        int percent = full ? (capped ? 100 : 0) : Math.clamp(exp * 100 / need, 0, 100);
        TextComponent.Builder line = Component.text();
        Component big =
                Component.text("EXP " + percent + "%", SMALL).font(Key.key("minecraft", "default"));
        line.append(big);
        float width = GlyphText.width(big);
        if (!full) {
            Component small =
                    Component.text(" (" + Math.max(0, exp) + "/" + need + ")", SMALL)
                            .font(GlyphText.SMALL_FONT);
            line.append(small);
            width += GlyphText.width(small);
        }
        line.append(Component.text(back(width), SMALL).font(FONT));
        return line.build();
    }

    /** Keep the icon and EXP line as siblings so the icon font cannot cascade into the text. */
    static Component title(Component line, int frame) {
        return frame < 0 ? line : Component.empty().append(air(frame)).append(line);
    }

    /**
     * Air timer frame {@code frame} followed by negative space, so it takes no width and the line
     * after it still starts at the title start (text.vsh moves the icon onto the crosshair).
     */
    static Component air(int frame) {
        char glyph = (char) (AIR_FIRST + Math.clamp(frame, 0, AIR_FRAMES - 1));
        return Component.text(glyph + back(AIR_ADVANCE), AIR).font(FONT);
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
