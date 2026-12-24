package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RhythmGameTest {
    @Test
    void fullCombo() {
        var g = new RhythmGame(0);
        byte[] notes = g.frame(0, true);
        int[] keys = {0, 2, 4, 1, 8};
        for (int i = 0; i < 128; i++) {
            int k = keys[notes[20 + i]];
            if (k == 0) continue;
            g.press(k, RhythmGame.time(i));
            g.press(k, RhythmGame.time(i) + 10);
            g.press(0, RhythmGame.time(i) + 100);
        }
        g.advance(32000);
        assertTrue(g.finished);
        assertEquals(71, g.best);
        assertEquals(71000, g.score());
        assertEquals(0, g.missed);
    }

    @Test
    void boundaryAndRelease() {
        var g = new RhythmGame(0);
        g.press(2, 1962);
        assertEquals(1, g.perfect);
        g.press(0, 2100);
        g.press(TideKeys.UP, 2695);
        assertEquals(1, g.good);
        g.press(0, 2800);
        g.press(TideKeys.LEFT, 3196);
        assertEquals(1, g.missed);
        assertEquals(0, g.combo);
        g.advance(32000);
        assertEquals(69, g.missed);
    }

    @Test
    void noChordOrHeldKeyScoring() {
        var g = new RhythmGame(2);
        g.press(2, 2040);
        g.press(0, 2050);
        g.press(6, 2060);
        g.advance(32000);
        assertEquals(71, g.missed);
        assertEquals(0, g.score());
    }

    @Test
    void boardChecksum() {
        var g = new RhythmGame(0);
        g.advance(12340);
        byte[] frame = g.frame(12340, false);
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += frame[i] & 255;
        assertEquals(sum, (frame[338] & 255) + 256 * (frame[339] & 255));
        assertEquals(1234, (frame[13] & 255) + 256 * (frame[14] & 255));
    }
}
