package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class SashimiTest {
    private static final Balance DEFAULTS = Balance.of(Map.of());

    @Test
    void onlyTheFiveRawFishRecipesUseTheBoard() {
        for (var style : Sashimi.Style.ALL) {
            Balance b = Balance.of(Map.of("kitchen.recipes." + style.key() + ".method", "cut"));
            assertEquals(
                    style, CookRules.Dish.of(b, "recipe/" + style.key()).style().orElseThrow());
            assertTrue(CookRules.Dish.of(DEFAULTS, style.key()).style().isEmpty());
        }
        assertTrue(
                CookRules.Dish.of(
                                Balance.of(Map.of("kitchen.recipes.tidal_salad.method", "cut")),
                                "tidal_salad")
                        .style()
                        .isEmpty());
    }

    private static void advance(Sashimi s, int n) {
        for (int i = 0; i < n; i++) s.tick();
    }

    @Test
    void everyBladeFrameHasAValidOffsetAndKeepsTheBoardCentered() {
        for (var style : Sashimi.Style.ALL) {
            for (int width = 1; width <= 9; width++) {
                var s = new Sashimi(style, DEFAULTS, false);
                s.width = width;
                for (int n = 0; n < 3; n++) {
                    s.input(false, false, true);
                    for (int j = 0; j < 37; j++) {
                        assertFrame(s);
                        s.tick();
                    }
                    s.input(false, false, false);
                    advance(s, 8);
                }
                assertFrame(s);
            }
        }
    }

    private static void assertFrame(Sashimi s) {
        String frame = SashimiBoard.frame(s);
        int pen = 0;
        for (int i = 0; i < frame.length(); i++) {
            int ch = frame.charAt(i);
            if (i % 2 == 0) {
                int delta = ch - 0xe800;
                assertTrue(Math.abs(delta) <= 150);
                pen += delta;
            } else {
                int width =
                        switch (ch & 0xffc0) {
                            case 0xe000, 0xe040, 0xe080 -> 225;
                            case 0xe100 -> 180;
                            case 0xe140 -> ch < 0xe160 ? 40 : ch < 0xe170 ? 20 : 25;
                            case 0xe200 -> 50;
                            case 0xe240 -> 25;
                            case 0xe280 -> 135;
                            case 0xe300 -> 40;
                            default -> throw new AssertionError(ch);
                        };
                pen += width * 2 / 5 + 1;
            }
        }
        assertEquals(144, pen);
    }

    @Test
    void threeAccurateCutsCompleteEveryPlate() {
        for (var style : Sashimi.Style.ALL) {
            var s = new Sashimi(style, DEFAULTS, false);
            for (int piece = 0; piece < 3; piece++) {
                while (s.width != s.target()) {
                    s.input(s.width > s.target(), s.width < s.target(), false);
                    s.input(false, false, false);
                }
                s.input(false, false, true);
                while (s.depth() < s.stop() && s.drawing()) s.tick();
                s.input(false, false, false);
                assertEquals(piece + 1, s.count);
                assertEquals(style.widths().get(piece), s.slice(piece));
                assertEquals(100, s.lastScore);
                advance(s, 7);
            }
            assertTrue(s.complete());
            assertFalse(s.done());
            advance(s, 15);
            assertTrue(s.done());
            assertEquals(1.0, s.performance());
            assertFalse(s.expired());
        }
    }

    @Test
    void holdDoesNotDoubleCutAndIdleNeverCompletes() {
        var s = new Sashimi(Sashimi.Style.SHAD, DEFAULTS, true);
        s.input(false, false, true);
        advance(s, 50);
        assertEquals(0, s.count);
        s.input(false, false, false);
        s.input(false, false, true);
        advance(s, 100);
        assertEquals(1, s.count);
        assertTrue(s.lastScore < 100);
        s.input(false, false, false);
        advance(s, 900);
        assertTrue(s.expired());
        assertFalse(s.done());
    }

    @Test
    void separateWidthAndDepthPenaltiesAndBounds() {
        var s = new Sashimi(Sashimi.Style.SNAPPER, DEFAULTS, false);
        s.input(false, false, true);
        s.input(false, false, false);
        assertEquals(50, s.lastScore);
        s.input(true, false, false);
        advance(s, 50);
        assertEquals(1, s.width);
        s.input(false, true, false);
        advance(s, 60);
        assertEquals(9, s.width);
        s.input(false, false, true);
        advance(s, 27);
        s.input(false, false, false);
        assertEquals(50, s.lastScore);
        assertEquals(14, s.used);
    }
}
