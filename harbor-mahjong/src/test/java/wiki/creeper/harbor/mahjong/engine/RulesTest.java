package wiki.creeper.harbor.mahjong.engine;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Room rules in self-play: round limits, and the rare rules do happen. */
class RulesTest {

    /**
     * Plays matches and returns {maxRound, south reached, aborts by reason [6], double rons,
     * nagashi}.
     */
    private static int[] play(Rules rules, int matches) {
        int[] out = new int[11];
        for (int m = 0; m < matches; m++) {
            Game g = new Game(500L + m, (c, s) -> {}, GameSettings.DEFAULT);
            g.setRules(rules);
            g.setBotLevel(m % 2 == 0 ? BotLevel.HARD : BotLevel.EASY);
            g.start();
            int ticks = 0;
            Result seen = null;
            while (!g.over()) {
                g.tick();
                out[0] = Math.max(out[0], g.round());
                if (g.round() >= 4) {
                    out[1] = 1;
                }
                Result r = g.result();
                if (g.phase() == Game.RESULT && r != null && !r.equals(seen)) {
                    seen = r;
                    if (r.kind() == Result.ABORT) {
                        out[2 + r.winTile()]++;
                    }
                    if (!g.moreResults.isEmpty()) {
                        out[8]++;
                    }
                    if (r.kind() == Result.DRAW && r.winTile() > 0) {
                        out[9]++;
                    }
                }
                assertTrue(++ticks < 2_000_000, "match hangs");
            }
            int top = Arrays.stream(g.scores).max().orElse(0);
            if (rules.has(Rules.F_WEST) && g.round() > 7 && g.round() < 12) {
                assertTrue(top >= Rules.TARGET || Arrays.stream(g.scores).min().orElse(0) < 0);
            }
        }
        System.out.println(rules + " " + Arrays.toString(out));
        return out;
    }

    @Test
    void halfGameStopsAtSouth4() {
        int[] r = play(new Rules(Rules.F_SOUTH | Rules.F_KUITAN), 60);
        // the round index steps past south 4 only as the match ends
        assertTrue(r[0] <= 8, "past south 4: " + r[0]);
        assertTrue(r[1] == 1);
    }

    @Test
    void westExtensionAndRareRules() {
        int[] r = play(Rules.RANKED, 200);
        assertTrue(r[0] <= 12, "past west 4: " + r[0]);
        int aborts = r[3] + r[4] + r[5] + r[6] + r[7];
        assertTrue(aborts > 0, "no abortive draw");
    }
}
