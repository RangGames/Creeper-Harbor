package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class WaypointArrowTest {

    /** Pen movement of a waypoint-font string (spaces and the 17-wide arrow glyph). */
    private static int moved(String glyphs) {
        int sum = 0;
        for (int i = 0; i < glyphs.length(); i++) {
            char c = glyphs.charAt(i);
            if (c >= '\uE200' && c < '\uE20A') {
                sum += 1 << (c - '\uE200');
            } else if (c >= '\uE210' && c < '\uE21A') {
                sum -= 1 << (c - '\uE210');
            } else if (c >= '\uE220' && c < '\uE228') {
                sum += 17;
            }
        }
        return sum;
    }

    @Test
    void measuresDefaultFont() {
        assertEquals(9 + 8 + 8 + 3 + 6 + 6 + 6, GlyphText.width(Component.text("바위섬 12m")));
        assertEquals(9 + 1, GlyphText.width(Component.text("가").decorate(TextDecoration.BOLD)));
        assertEquals(9 + 8 + 9 + 3 + 8 + 9, GlyphText.width(Component.text("로비로 이동")));
        assertEquals(9 + 9, GlyphText.width(Component.text("있었")));
        assertEquals(2 + 6, GlyphText.width(Component.text("·").append(Component.text("▲"))));
    }

    @Test
    void spacesAddUp() {
        for (int n : new int[] {0, 1, -1, 37, -54, 511, -1023}) {
            assertEquals(n, moved(GlyphText.space(n)));
        }
    }

    @Test
    void arrowTakesNoWidthAndSitsInTheMiddle() {
        Component text = Component.text("바위섬 12m");
        Component line = WaypointArrow.above(text, 0);
        String glyphs = ((TextComponent) line.children().getFirst()).content();
        assertEquals(0, moved(glyphs));
        // pen position where the arrow glyph starts, plus its center (8) = middle of the text
        int lead = moved(glyphs.substring(0, glyphs.indexOf((char) ('\uE220' + 3))));
        assertEquals(Math.round(GlyphText.width(text) / 2f), lead + 8);
    }
}
