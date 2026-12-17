package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Collections;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class JournalTest {
    private static final Journal.Card CARD =
            new Journal.Card(
                    "First",
                    true,
                    List.of(
                            new Journal.Goal(
                                    "Finishing a very long objective that cannot fit on one line",
                                    2,
                                    9),
                            new Journal.Goal("Ready", 1, 1)));

    @Test
    void threeIsTheLimitEvenWithNotices() {
        for (int rows = 0; rows <= 4; rows++) {
            StatusLine three = new StatusLine();
            StatusLine four = new StatusLine();
            Journal.draw(three, Collections.nCopies(3, CARD), rows);
            Journal.draw(four, Collections.nCopies(4, CARD), rows);
            assertEquals(three.build(), four.build());
            String text = PlainTextComponentSerializer.plainText().serialize(three.build());
            assertEquals(3, text.split("2/9", -1).length - 1);
            assertEquals(3, text.split("1/1", -1).length - 1);
        }
    }

    @Test
    void emptyAndShortLists() {
        for (int n = 0; n <= 3; n++) {
            StatusLine line = new StatusLine();
            Journal.draw(line, Collections.nCopies(n, CARD), 0);
            String text = PlainTextComponentSerializer.plainText().serialize(line.build());
            assertEquals(n, text.split("First", -1).length - 1);
            assertEquals(n == 0, text.isEmpty());
        }
    }

    @Test
    void bottomEdgeFollowsTheRenderedLineCount() {
        assertEquals(215, Journal.heightPixels(3, 1));
        assertEquals(65, Journal.heightPixels(1, 1));
        assertEquals(143, Journal.heightPixels(2, 1));
        var wrapped = new Journal.Card("Test", false, List.of(CARD.goals().getFirst()));
        assertEquals(2, Journal.goalLines(wrapped, 4).size());
        assertEquals(231, Journal.heightPixels(3, Journal.goalLines(wrapped, 4).size()));
        for (int n = 1; n <= 3; n++) {
            for (int lines = 0; lines <= (n == 3 ? 4 : 2); lines++) {
                int height = Journal.heightPixels(n, lines);
                assertTrue(height % 24 >= 5 && height % 2 == 1 && height <= 264);
                if (lines > 0) assertEquals(16, Journal.heightPixels(n, lines + 1) - height);
            }
        }
    }

    @Test
    void objectivesAndCountsUseTheWalletFontEvenWhenWrappedOrTruncated() {
        var wallet = Journal.amount(10, Component.text("골드"));
        for (int limit : List.of(2, 4)) {
            var lines = Journal.goalLines(CARD, limit);
            for (var line : lines) {
                assertEquals(wallet.font(), line.font());
                for (var count : line.children()) assertEquals(wallet.font(), count.font());
                assertTrue(GlyphText.width(line) <= 89);
            }
        }
    }

    @Test
    void widthsRespectTheInsets() {
        for (long n : new long[] {0, 1_000_000, 999_999_999, Long.MAX_VALUE}) {
            assertTrue(GlyphText.width(Journal.amount(n, Component.text("골드"))) <= 52);
        }
        assertTrue(GlyphText.width(Journal.fit("항구 재건 의뢰 ".repeat(10), 76, false)) <= 76);
    }
}
