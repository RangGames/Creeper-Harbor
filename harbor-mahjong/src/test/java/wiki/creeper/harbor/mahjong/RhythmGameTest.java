package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RhythmGameTest {
    private static byte[] frame(RhythmGame game, int ms, boolean ready, int serial) {
        byte[] b = new byte[RhythmGame.FRAME_SIZE];
        game.frame(ms, ready, serial, b);
        return b;
    }

    @Test
    void reuseDoesNotLeakOldNotesOrHits() {
        var track = RhythmTrack.load().getFirst();
        var g = new RhythmGame(track, 1);
        var buf = frame(g, 2100, false, 9);
        g.press(1, 2470, 2500);
        g.frame(2510, false, 10, buf);
        assertArrayEquals(frame(g, 2510, false, 10), buf);
        var menu = new RhythmGame(track, 0);
        menu.frame(0, true, 11, buf);
        assertArrayEquals(frame(menu, 0, true, 11), buf);
    }

    @Test
    void allCharts() {
        var library = RhythmTrack.load();
        assertEquals(18, library.size());
        for (var track : library) {
            int count = 0;
            for (int d = 0; d < 3; d++) {
                var g = new RhythmGame(track, d);
                for (var n : track.notes())
                    if (n.level() <= d) {
                        g.press((new int[] {2, 4, 1, 8})[n.lane()], n.time(), n.time());
                    }
                g.advance(track.length());
                assertTrue(g.finished);
                assertTrue(g.best > count);
                assertEquals(g.best * 1000, g.score());
                assertEquals(0, g.missed);
                if (track.index() == 0 && d == 1) assertEquals(58, g.best);
                count = g.best;
                var miss = new RhythmGame(track, d);
                miss.advance(track.length());
                assertEquals(count, miss.missed);
                var b = frame(g, track.length(), false, 1);
                assertEquals(count, read(b, 10));
                assertEquals(count, read(b, 12));
                assertEquals(track.length() / 10, read(b, 24));
            }
        }
    }

    private static int read(byte[] b, int pos) {
        return (b[pos] & 255) + 256 * (b[pos + 1] & 255);
    }

    @Test
    void rollingBoard() {
        for (var track : RhythmTrack.load()) {
            var g = new RhythmGame(track, 2);
            for (int ms = 0; ms < track.length(); ms += 100) {
                g.advance(ms);
                byte[] b = frame(g, ms, false, ms / 100);
                int sum = 0;
                for (int i = 0; i < 338; i++) sum += b[i] & 255;
                assertEquals(sum, read(b, 338));
                for (var n : track.notes()) {
                    if (n.time() > ms + 3000) break;
                    if (n.time() < ms) continue;
                    int slot = 32 + 3 * ((n.time() / 100) % 48);
                    assertEquals(n.time() / 10, read(b, slot));
                    assertEquals(n.lane() + 1, b[slot + 2]);
                    int beat = 188 + 2 * ((n.time() / 100) % 48);
                    assertEquals(n.level() < 2 ? n.time() / 10 : 0, read(b, beat));
                }
            }
        }
    }

    @Test
    void boundaryAndWrongKey() {
        var g = new RhythmGame(RhythmTrack.load().getFirst(), 1);
        g.press(1 | 8, 2392, 2500);
        g.press(1, 2465, 2570);
        g.press(8, 2480, 2590);
        assertEquals(1, g.perfect);
        assertEquals(1, g.combo);
        var b = frame(g, 2590, false, 1);
        assertEquals(1, b[3]);
        assertEquals(250, read(b, 182));
        assertEquals(1, b[184]);
        g.press(4, 3125, 3210);
        assertEquals(1, g.good);
        assertEquals(2, frame(g, 3210, false, 2)[181]);
        g.press(8, 3470, 3550);
        assertEquals(2, g.combo);
        g.advance(3626);
        assertEquals(1, g.missed);
        assertEquals(0, g.combo);
        g.advance(32000);
        assertEquals(56, g.missed);
    }

    @Test
    void overlapChoosesNearestOnce() {
        var track =
                new RhythmTrack(
                        0,
                        "test",
                        3200,
                        java.util.List.of(
                                new RhythmTrack.Note(2000, 0, 0),
                                new RhythmTrack.Note(2180, 1, 0)));
        var g = new RhythmGame(track, 2);
        g.press(15, 2000, 2000);
        assertEquals(0, g.score());
        g.press(6, 2120, 2170);
        g.advance(2350);
        assertEquals(1, g.missed);
        assertEquals(1, g.perfect);
        assertEquals(1, g.combo);
        assertEquals(1, frame(g, 2350, false, 3)[3]);
    }

    @Test
    void wrap() {
        assertEquals(17, RhythmGame.selection(0, 1, 1, 4, 18));
        assertEquals(0, RhythmGame.selection(17, 4, 1, 4, 18));
        assertEquals(2, RhythmGame.selection(0, 2, 2, 8, 3));
        assertEquals(1, RhythmGame.selection(1, 10, 2, 8, 3));
    }
}
