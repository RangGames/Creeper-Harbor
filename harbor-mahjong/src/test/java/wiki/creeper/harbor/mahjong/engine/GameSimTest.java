package wiki.creeper.harbor.mahjong.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GameSimTest {

    /** Bot-only matches always end, keep 136 tiles and keep the points total. */
    @Test
    void botMatchesFinish() {
        Map<Cue, Integer> cues = new EnumMap<>(Cue.class);
        int[] results = new int[5];
        for (long seed = 1; seed <= 200; seed++) {
            Game g = new Game(seed, (c, s) -> cues.merge(c, 1, Integer::sum), GameSettings.DEFAULT);
            g.start();
            int ticks = 0;
            int lastPhase = -1;
            while (!g.over()) {
                g.tick();
                assertTrue(++ticks < 200_000, "seed " + seed + " hangs");
                checkTiles(g, seed);
                int points = g.sticks() * 1000;
                for (int s = 0; s < 4; s++) {
                    points += g.score(s);
                }
                if (g.phase() != Game.RESULT) {
                    assertTrue(points <= 100_000, "seed " + seed);
                }
                if (g.phase() == Game.RESULT && lastPhase != Game.RESULT) {
                    Result r = g.result();
                    assertTrue(r != null);
                    results[r.kind()]++;
                    int sum = 0;
                    for (int d : r.delta()) {
                        sum += d;
                    }
                    assertTrue(sum >= 0, "seed " + seed);
                    for (int s = 0; s < 4; s++) {
                        byte[] screen = Screen.encode(g, s, false);
                        assertEquals(Screen.SIZE, screen.length);
                    }
                }
                lastPhase = g.phase();
            }
            boolean[] ranks = new boolean[4];
            for (int s = 0; s < 4; s++) {
                ranks[g.rank(s)] = true;
            }
            for (boolean r : ranks) {
                assertTrue(r, "ranks are a permutation, seed " + seed);
            }
        }
        assertTrue(results[Result.RON] > 50, "rons " + results[Result.RON]);
        assertTrue(results[Result.TSUMO] > 20, "tsumos " + results[Result.TSUMO]);
        assertTrue(results[Result.DRAW] > 5, "draws " + results[Result.DRAW]);
        assertTrue(cues.getOrDefault(Cue.RIICHI, 0) > 50);
        assertTrue(cues.getOrDefault(Cue.PON, 0) > 20);
        assertTrue(cues.getOrDefault(Cue.CHI, 0) > 20);
    }

    private static void checkTiles(Game g, long seed) {
        int[] all = new int[Tiles.KINDS];
        for (int s = 0; s < 4; s++) {
            Seat seat = g.seat(s);
            for (int k = 0; k < Tiles.KINDS; k++) {
                all[k] += seat.hand[k];
                assertTrue(seat.hand[k] >= 0, "seed " + seed);
            }
            for (int e : seat.river) {
                if ((e & Seat.RIVER_CALLED) == 0) {
                    all[e & 63]++;
                }
            }
            for (Meld m : seat.melds) {
                m.addTo(all);
            }
            int n = seat.handCount() + 3 * seat.melds.size();
            boolean holding =
                    (g.phase() == Game.TURN || g.phase() == Game.CALLED) && g.current() == s;
            if (g.phase() != Game.RESULT && g.phase() != Game.END) {
                assertEquals(holding ? 14 : 13, n, "seed " + seed + " seat " + s);
            }
        }
        int inPlay = 0;
        for (int k = 0; k < Tiles.KINDS; k++) {
            assertTrue(all[k] <= 4, "seed " + seed + " kind " + k);
            inPlay += all[k];
        }
        assertTrue(inPlay <= 136);
    }

    /** A human seat that only answers when asked: the game waits and resumes. */
    @Test
    void humanSeatDrivesTheTurn() {
        Game g = new Game(7, (c, s) -> {}, GameSettings.DEFAULT);
        g.setHuman(0, true);
        g.start();
        int ticks = 0;
        int rounds = 0;
        while (!g.over() && ticks < 400_000) {
            g.tick();
            ticks++;
            if (g.reactOptions(0).any()) {
                Options.React r = g.reactOptions(0);
                assertTrue(r.ron() ? g.ron(0) : g.pass(0));
            }
            if (g.turnOptions(0).allowed().length > 0
                    && (g.phase() == Game.TURN || g.phase() == Game.CALLED)
                    && g.current() == 0) {
                if (!g.declareTsumo(0)) {
                    boolean done = g.discardSlot(0, 13);
                    for (int slot = 12; !done && slot >= 0; slot--) {
                        done = g.discardSlot(0, slot);
                    }
                    assertTrue(done);
                }
            }
            if (g.phase() == Game.RESULT && !g.isReady(0)) {
                rounds++;
                g.next(0);
            }
        }
        assertTrue(g.over(), "match ends");
        assertTrue(rounds >= 4);
    }
}
