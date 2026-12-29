package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class OxGameTest {
    private static final String ONE = "1\t회로\tQ1\t1\tA1";
    private static final String TWO = "19\t수학\tQ2\t0\tA2";

    private static void ticks(OxGame game, int ticks) {
        for (int i = 0; i < ticks; i++) game.tick();
    }

    @Test
    void validatesFieldsAndSparseIds() {
        var bank = OxGame.parse(List.of(ONE, TWO));
        assertEquals("회로", bank.getFirst().type());
        assertEquals("O", bank.getFirst().symbol());
        assertEquals("X", bank.getLast().symbol());
        assertThrows(IllegalArgumentException.class, () -> OxGame.parse(List.of()));
        for (String invalid :
                List.of(
                        "bad",
                        TWO.replace("수학", ""),
                        TWO.replace("Q2", "Q1"),
                        TWO.replace("19", "1"),
                        TWO.replace("0", "2"))) {
            assertThrows(IllegalArgumentException.class, () -> OxGame.parse(List.of(ONE, invalid)));
        }
    }

    @Test
    void clearWithLastSecondChange() {
        var game = new OxGame(OxGame.parse(List.of(ONE)));
        assertFalse(game.choose(true));
        ticks(game, 59);
        assertEquals(OxGame.Phase.READY, game.phase());
        assertEquals(1, game.seconds());
        assertTrue(game.tick());
        assertEquals(7, game.seconds());
        assertTrue(game.choose(false));
        assertFalse(game.choose(false));
        ticks(game, 139);
        assertEquals(0, game.score());
        assertTrue(game.choose(true));
        assertTrue(game.tick());
        assertEquals(OxGame.Phase.EXPLANATION, game.phase());
        assertEquals(1, game.score());
        assertFalse(game.choose(false));
        ticks(game, 59);
        assertEquals(1, game.seconds());
        game.tick();
        assertEquals(OxGame.Phase.COMPLETE, game.phase());
        assertEquals(1, game.score());
        assertFalse(game.tick());
    }

    @Test
    void timeoutNeverCountsAsX() {
        var game = new OxGame(OxGame.parse(List.of(TWO)));
        ticks(game, 200);
        assertTrue(game.unanswered());
        assertEquals(OxGame.Phase.WRONG, game.phase());
        assertEquals(0, game.score());
        assertFalse(game.choose(false));
    }

    @Test
    void noRepeatAndOnlyCompletedAnswersCount() {
        var game = new OxGame(OxGame.parse(List.of(ONE, TWO)));
        ticks(game, 60);
        var first = game.current();
        assertTrue(game.choose(first.answer()));
        ticks(game, 140);
        assertEquals(first, game.current());
        assertEquals(1, game.score());
        ticks(game, 60);
        assertTrue(game.unanswered());
        assertNotEquals(first, game.current());
        assertEquals(1, game.score());
        assertTrue(game.choose(!game.current().answer()));
        ticks(game, 140);
        assertEquals(OxGame.Phase.WRONG, game.phase());
        assertEquals(1, game.score());
    }

    @Test
    void fastSubmitAndSkipCannotDoubleScore() {
        var game = new OxGame(OxGame.parse(List.of(ONE, TWO)));
        assertFalse(game.advance());
        ticks(game, 60);
        assertFalse(game.advance());
        game.choose(game.current().answer());
        assertTrue(game.advance());
        assertEquals(1, game.score());
        assertEquals(7, game.seconds());
        assertTrue(game.unanswered());
        assertFalse(game.advance());
        game.choose(game.current().answer());
        ticks(game, 140);
        assertEquals(3, game.seconds());
        assertTrue(game.advance());
        assertEquals(OxGame.Phase.COMPLETE, game.phase());
        assertEquals(2, game.score());
        assertFalse(game.advance());
    }

    @Test
    void immediateErrorStopsAndFastLastAnswerCounts() {
        for (boolean right : List.of(false, true)) {
            var game = new OxGame(OxGame.parse(List.of(ONE)));
            ticks(game, 60);
            game.choose(right);
            assertTrue(game.advance());
            assertEquals(right ? OxGame.Phase.COMPLETE : OxGame.Phase.WRONG, game.phase());
            assertEquals(right ? 1 : 0, game.score());
            assertFalse(game.advance());
        }
    }
}
