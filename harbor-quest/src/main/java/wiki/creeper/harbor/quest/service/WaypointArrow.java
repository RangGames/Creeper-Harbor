package wiki.creeper.harbor.quest.service;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import wiki.creeper.harbor.core.api.GlyphText;

/**
 * Direction arrow picture drawn above the tracking action bar text (the {@code harbor:waypoint}
 * font of the resource pack). The action bar centers its whole line, so the arrow glyph is placed
 * with spaces that add up to zero width: it moves to the middle of the text, draws, and moves back
 * to where the text starts. The text width is measured with the vanilla default font advances
 * ({@link GlyphText}).
 */
final class WaypointArrow {

    /** Every arrow glyph advances this much (a near-invisible marker pixel fixes its ink width). */
    private static final int GLYPH_ADVANCE = 17;

    /** Visual center of an arrow within its glyph (the frames are centered in 16-pixel cells). */
    private static final int GLYPH_CENTER = 8;

    /**
     * Arrow frames in the texture, left to right: ↙ ← ↖ ↑ ↗ → ↘ ↓. Index = {@link
     * Tracker#direction} (↑ ↗ → ↘ ↓ ↙ ← ↖).
     */
    private static final int[] FRAME = {3, 4, 5, 6, 7, 0, 1, 2};

    private WaypointArrow() {}

    /**
     * The text with the arrow of the given direction (0-7, see {@link Tracker#direction}) above.
     */
    static Component above(Component text, int direction) {
        int lead = Math.round(GlyphText.width(text) / 2f) - GLYPH_CENTER;
        String glyphs =
                GlyphText.space(lead)
                        + (char) (0xE220 + FRAME[Math.floorMod(direction, 8)])
                        + GlyphText.space(-lead - GLYPH_ADVANCE);
        return Component.text()
                .append(
                        Component.text(glyphs, NamedTextColor.WHITE)
                                .font(GlyphText.SPACE_FONT)
                                .shadowColor(ShadowColor.none()))
                .append(text)
                .build();
    }
}
