package wiki.creeper.harbor.social.hud;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import wiki.creeper.harbor.core.api.GlyphText;

/**
 * Builds the status HUD's boss bar title (pack font {@code harbor:status}, read by text.vsh and
 * position_tex_color.vsh {@code hbStatus}). The title is zero wide, so the client starts it at the
 * screen centre; each part is moved right into its own lane ({@code 4096 + 256 * lane} GUI pixels
 * from there), drawn, and moved back by its width. The lane tells the shader what the part is,
 * where it goes, how faded it is and how far a sliding notice still is below its place.
 */
final class StatusLine {

    static final Key FONT = Key.key("harbor", "status");

    static final int PANEL_TOP = 0;
    static final int PANEL_BOTTOM = 1;
    static final int FACE = 2;
    static final int TITLE = 3;
    static final int NAME = 4;
    static final int ROW_TOP = 5;
    static final int ROW_BOTTOM = 8;
    static final int ROW_TEXT = 11;

    /** Fully shown (alpha levels 0..15). */
    static final int OPAQUE = 15;

    /** Rows of notices and the distance between them (GUI px). */
    static final int ROWS = 3;

    static final int ROW_PITCH = 25;

    private static final int BASE = 4096;
    private static final int LANE = 256;

    // Bitmap glyphs of harbor:status: advance = round(texture width / 2) + 1
    private static final String PANEL_TOP_GLYPH = "";
    private static final String PANEL_BOTTOM_GLYPH = "";
    private static final String ROW_TOP_GLYPHS = "" + move(-1) + "";
    private static final String ROW_BOTTOM_GLYPHS = "" + move(-1) + "";
    private static final float PANEL_WIDTH = 104;
    private static final float ROW_WIDTH = 81 - 1 + 72;

    /** Advance of a player head text object (proposed; it only matters as the last part). */
    private static final float FACE_WIDTH = 8;

    private final TextComponent.Builder out = Component.text();
    private int extraWidth;

    /** Measure the level and name as one label so the panel and wallet move together. */
    StatusLine panel(Component title, int level, String playerName) {
        Component name = Component.text(playerName, NamedTextColor.WHITE);
        if (level > 0) {
            name = Component.text("Lv." + level + " ", TextColor.color(0x83ffe6)).append(name);
        }
        float nameWidth = GlyphText.width(name);
        // Keep short names unchanged. Leave seven pixels before the clock even at GUI width 320.
        extraWidth = Math.clamp((int) Math.ceil(nameWidth * 1.3 - 65.0), 0, 20);
        // Panel dy 1..5 belongs to the activity feed. The name has its own unused dy range.
        int panelCode = extraWidth == 0 ? 0 : 5 + extraWidth;
        int shrink =
                nameWidth <= 50
                        ? 0
                        : Math.clamp(
                                (int) Math.ceil((1.3 - (65.0 + extraWidth) / nameWidth) * 40),
                                0,
                                25);
        part(PANEL_TOP, OPAQUE, panelCode, glyphs(PANEL_TOP_GLYPH), PANEL_WIDTH);
        part(PANEL_BOTTOM, OPAQUE, panelCode, glyphs(PANEL_BOTTOM_GLYPH), PANEL_WIDTH);
        part(TITLE, OPAQUE, 0, title, GlyphText.width(title));
        part(NAME, OPAQUE, shrink, name, nameWidth);
        return this;
    }

    /** A notice in row {@code slot} (0 = top) at {@code alpha}, {@code dy} px below its place. */
    StatusLine row(int slot, int alpha, int dy, Component text, float width) {
        part(ROW_TOP + slot, alpha, dy, glyphs(ROW_TOP_GLYPHS), ROW_WIDTH);
        part(ROW_BOTTOM + slot, alpha, dy, glyphs(ROW_BOTTOM_GLYPHS), ROW_WIDTH);
        part(ROW_TEXT + slot, alpha, dy, text, width);
        return this;
    }

    /** The face (a player head text object), added last: its advance is not known exactly. */
    StatusLine face(Component head) {
        part(FACE, OPAQUE, 0, head, FACE_WIDTH);
        return this;
    }

    Component build() {
        return out.build();
    }

    private void part(int element, int alpha, int dy, Component content, float width) {
        place(element, Math.clamp(alpha, 0, 15) + 16 * Math.clamp(dy, 0, 25), 0, content, width);
    }

    void sprite(int element, int code, float x, char glyph, float advance) {
        place(element, code, x, glyphs(String.valueOf(glyph)), advance);
    }

    void label(int element, int code, float x, Component label) {
        place(element, code, x, label, GlyphText.width(label));
    }

    private void place(int element, int code, float x, Component content, float advance) {
        // Element 14 is shared with the right-aligned clock (codes 32 and up).
        if (element == 14 && code < 32) x += extraWidth;
        double start = BASE + (element + 16 * code) * (double) LANE + x;
        out.append(Component.text(move(start)).font(FONT));
        out.append(content);
        out.append(Component.text(move(-start - advance)).font(FONT));
    }

    private static Component glyphs(String s) {
        return Component.text(s, NamedTextColor.WHITE).font(FONT);
    }

    /**
     * Space glyphs of harbor:status moving the pen by {@code px}, rounded to half a pixel: U+E300+k
     * moves right by 2^(k-1) px, U+E320+k left (k = 0..22).
     */
    static String move(double px) {
        long halves = Math.round(Math.abs(px) * 2);
        char base = px < 0 ? '' : '';
        StringBuilder sb = new StringBuilder();
        for (int k = 22; k >= 0; k--) {
            if ((halves & (1L << k)) != 0) {
                sb.append((char) (base + k));
            }
        }
        return sb.toString();
    }
}
