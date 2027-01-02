package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.ClickHints;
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
    void mouseInstructionsSurvivePagingWithoutDoublingTheLabel() {
        for (String side : List.of("우", "좌", "좌·우")) {
            String text = "주민에게 " + side + "클릭으로 말을 거세요.";
            var row = ClickHints.decorate(Component.text(text));
            assertEquals(text, QuestEngine.plain(row));
            String longText = (text + " ").repeat(5).strip();
            var pages = QuestLines.pages(ClickHints.decorate(Component.text(longText)));
            assertTrue(pages.size() > 1);
            assertEquals(
                    longText, String.join(" ", pages.stream().map(QuestEngine::plain).toList()));
        }
    }

    @Test
    void measuresDefaultFont() {
        // Pretendard at GUI scale 2: Hangul 6, space 1.5, '1' 3, '2' 4, 'm' 6
        assertEquals(6 * 3 + 1.5f + 3 + 4 + 6, GlyphText.width(Component.text("바위섬 12m")));
        assertEquals(6 + 1, GlyphText.width(Component.text("가").decorate(TextDecoration.BOLD)));
        assertEquals(6 * 5 + 1.5f, GlyphText.width(Component.text("로비로 이동")));
        assertEquals(1.5f + 7, GlyphText.width(Component.text("·").append(Component.text("▲"))));
    }

    @Test
    void spacesAddUp() {
        for (int n : new int[] {0, 1, -1, 37, -54, 511, -1023}) {
            assertEquals(n, moved(GlyphText.space(n)));
        }
    }

    @Test
    void halfPixelSpaces() {
        assertEquals(GlyphText.space(2) + '\uE20F', GlyphText.space(2.5f));
        assertEquals(GlyphText.space(-2) + '\uE21F', GlyphText.space(-2.5f));
        assertEquals(GlyphText.space(3), GlyphText.space(3f));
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

    @Test
    void mouseButtonsRetainTheirFontInDirectionsAndLongSpeech() {
        var mini = MiniMessage.miniMessage();
        for (String button : List.of("좌클릭", "우클릭", "좌·우클릭")) {
            String raw = "항구 낚시터 · 낚싯대를 들고 물에 " + button;
            Component goal = mini.deserialize(ClickHints.template(raw));
            assertEquals(raw, QuestTexts.plain(goal));
            var label =
                    mini.deserialize(
                            "<white><target></white> 114m ▼16m", Tracker.waypointLabel(goal));
            assertEquals(raw + " 114m ▼16m", QuestTexts.plain(label));
            String font = "harbor:mouse";
            assertTrue(mini.serialize(label).contains(font));
            for (int dir = 0; dir < 8; dir++) {
                var hint = WaypointArrow.above(label, dir);
                assertEquals(label, hint.children().getLast());
            }
            var pages = QuestLines.pages(goal.append(Component.text(" 다음 안내를 확인하세요.".repeat(5))));
            assertTrue(pages.size() > 1);
            assertTrue(mini.serialize(pages.getFirst()).contains(font));
        }
    }
}
