package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

class DecisionButtonTest {
    @Test
    void confirmationCaptionsSurviveThePackShadowFilter() {
        for (int width : new int[] {108, 150}) {
            for (boolean yes : new boolean[] {true, false}) {
                String caption = yes ? "수리한다" : "그만둔다";
                var label = Component.text(caption).append(Component.text("!"));
                var face = DecisionButton.face(label, width, yes);
                var ink = (TextComponent) face.children().get(1);
                assertEquals(caption, ink.content());
                assertEquals(ink.color(), ink.children().getFirst().color());
                assertVisible(ink);
            }
        }
    }

    private static void assertVisible(Component text) {
        int rgb = java.util.Objects.requireNonNull(text.color()).value();
        assertTrue(rgb == 0 || (rgb & 0xC0C0C0) != 0, text.toString());
    }

    @Test
    void decisionsAreColoredByMeaningWithoutTouchingNavigation() {
        for (String s : new String[] {"목록", "뒤로", "이전", "전체", "예시", "다음"}) {
            var c = Component.text(s);
            assertSame(c, DecisionButton.choice(c, 150));
        }
        for (int w : new int[] {96, 108, 149, 150, 250}) {
            for (String s : new String[] {"사용하기", "예", "수락", "거절", "아니오", "끄기"}) {
                boolean yes = "사용하기 예 수락".contains(s);
                var c = DecisionButton.choice(Component.text(s), w);
                var face = (TextComponent) c.children().getFirst();
                int first = yes ? 0xe401 : 0xe411;
                assertEquals("harbor:decision", face.font().asString());
                var glyphs =
                        face.content().chars().filter(x -> x >= first && x <= first + 4).toArray();
                assertEquals(first, glyphs[0]);
                assertEquals(first + 4, glyphs[glyphs.length - 1]);
                assertEquals(
                        w,
                        java.util.Arrays.stream(glyphs)
                                .map(x -> new int[] {4, 32, 8, 1, 4}[x - first])
                                .sum());
                assertVisible(c.children().get(1));
                assertEquals(s, ((TextComponent) c.children().get(1)).content());
            }
        }
    }
}
