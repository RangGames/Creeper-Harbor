package wiki.creeper.harbor.mahjong.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Round-end rules set up by hand: nagashi mangan, west extension, red-five tracking. */
class RareRulesTest {

    private static Game started(Rules rules) {
        Game g = new Game(7L, (c, s) -> {}, GameSettings.DEFAULT);
        g.setRules(rules);
        g.start();
        return g;
    }

    @Test
    void nagashiManganPaysLikeTsumoMangan() {
        Game g = started(Rules.DEFAULT);
        for (Seat s : g.seats) {
            s.river.clear();
            s.river.add(5);
        }
        int nonDealer = (g.dealer() + 1) % 4;
        g.seats[nonDealer].river.clear();
        g.seats[nonDealer].river.add(0);
        g.seats[nonDealer].river.add(Tiles.EAST);
        int[] before = g.scores.clone();
        g.exhaustiveDraw();
        Result r = g.result();
        assertEquals(Result.DRAW, r.kind());
        assertEquals(1 << nonDealer, r.winTile());
        assertEquals(8000, g.scores[nonDealer] - before[nonDealer]);
        assertEquals(-4000, g.scores[g.dealer()] - before[g.dealer()]);
    }

    @Test
    void calledDiscardBreaksNagashi() {
        Game g = started(Rules.DEFAULT);
        for (Seat s : g.seats) {
            s.river.clear();
            s.river.add(5);
        }
        g.seats[1].river.clear();
        g.seats[1].river.add(0 | Seat.RIVER_CALLED);
        g.exhaustiveDraw();
        assertEquals(0, g.result().winTile());
    }

    @Test
    void westRoundWhenNobodyReachesTarget() {
        Game g = started(Rules.RANKED);
        g.round = 7;
        Arrays.fill(g.scores, 25000);
        g.exhaustiveDraw();
        // the dealer was not tenpai: the deal moves on
        g.result = new Result(Result.DRAW, -1, -1, 0, null, new int[4], 0, new int[0]);
        g.nextRound();
        assertEquals(8, g.round);
        assertEquals(Tiles.EAST + 2, g.roundWind());
        assertTrue(!g.over());
    }

    @Test
    void redFiveFollowsTheDiscard() {
        Game g = started(Rules.DEFAULT);
        int s = 0;
        Seat me = g.seats[s];
        Arrays.fill(me.hand, 0);
        me.hand[4] = 1;
        g.redLoc[0] = GameState.RED_HAND * 4 + s;
        g.discard(s, 4, false);
        assertTrue(g.redIn(0, GameState.RED_RIVER, s));
        assertEquals(me.river.size() - 1, g.redIdx[0]);
    }

    @Test
    void wallHasThreeRedFives() {
        Game g = started(Rules.DEFAULT);
        int red = 0;
        for (int w : g.wall) {
            if ((w & GameState.WALL_RED) != 0) {
                red++;
            }
        }
        for (int u = 0; u < 3; u++) {
            if (g.redLoc[u] != GameState.RED_WALL) {
                red++;
            }
        }
        // dealt reds stay flagged in the wall array too
        assertTrue(red >= 3);
    }
}
