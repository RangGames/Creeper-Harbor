package wiki.creeper.harbor.mahjong.engine;

import java.util.Arrays;
import java.util.List;

/**
 * Round ends: wins and payments, draws (exhaustive and abortive), the next round, the match end.
 */
public abstract class GameResults extends GameTurns {

    GameResults(long seed, GameListener listener, GameSettings settings) {
        super(seed, listener, settings);
    }

    /** Four riichi, four same winds on the first go-around, or four kans by several players. */
    int abortAfterDiscard() {
        if (!rules.abortive() || chankan) {
            return 0;
        }
        int riichi = 0;
        for (Seat x : seats) {
            if (x.riichi > 0) {
                riichi++;
            }
        }
        if (riichi == 4) {
            return Result.ABORT_RIICHI;
        }
        if (discards == 4 && !anyCall && Tiles.wind(lastTile)) {
            boolean same = true;
            for (Seat x : seats) {
                if (x.river.size() != 1 || (x.river.getFirst() & 63) != lastTile) {
                    same = false;
                }
            }
            if (same) {
                return Result.ABORT_WINDS;
            }
        }
        if (kans >= 4) {
            int owners = 0;
            for (Seat x : seats) {
                for (Meld m : x.melds) {
                    if (m.type() == Meld.Type.OPEN_KAN || m.type() == Meld.Type.CONCEALED_KAN) {
                        owners++;
                        break;
                    }
                }
            }
            if (owners > 1) {
                return Result.ABORT_KANS;
            }
        }
        return 0;
    }

    /** Nine kinds of terminals and honors on the first draw, before any call. */
    public boolean canNineTerminals(int s) {
        Seat me = seats[s];
        if (!rules.abortive()
                || phase != TURN
                || cur != s
                || anyCall
                || drawn < 0
                || !me.river.isEmpty()) {
            return false;
        }
        return orphanKinds(me.hand) >= 9;
    }

    static int orphanKinds(int[] hand) {
        int n = 0;
        for (int k : Tiles.ORPHANS) {
            if (hand[k] > 0) {
                n++;
            }
        }
        return n;
    }

    /** Declares the nine-terminals draw. */
    public boolean declareNineTerminals(int s) {
        if (!canNineTerminals(s)) {
            return false;
        }
        abortiveDraw(Result.ABORT_NINE);
        return true;
    }

    void abortiveDraw(int reason) {
        result = new Result(Result.ABORT, -1, -1, reason, null, new int[4], 0, new int[0]);
        phase = RESULT;
        timer = 0;
        waitedTicks = 0;
        Arrays.fill(nextReady, false);
        animate(ACT_DRAW_GAME, dealer(), 0);
        listener.cue(Cue.DRAW_GAME, dealer());
    }

    // ------------------------------------------------------------------ round end

    @Override
    void win(int s, int loser, int tile, ScoreResult r) {
        result = settle(s, loser, tile, r, true);
        showWin(result);
    }

    /**
     * Several rons on one tile: each winner is paid by the discarder; honba and riichi sticks go to
     * the first winner after the discarder. The cards are shown one after another.
     */
    void winMany(int[] winners, int loser, int tile, ScoreResult[] scored) {
        for (int i = 0; i < winners.length; i++) {
            Result r = settle(winners[i], loser, tile, scored[i], i == 0);
            if (i == 0) {
                result = r;
            } else {
                moreResults.add(r);
            }
        }
        Result first = result;
        if (first != null) {
            showWin(first);
        }
        for (int i = 1; i < winners.length; i++) {
            listener.cue(Cue.RON, winners[i]);
        }
    }

    /** Pays one win (with responsibility payment) and returns its card. */
    private Result settle(int s, int loser, int tile, ScoreResult r, boolean bonus) {
        int[] delta = new int[4];
        int base = r.basePoints();
        boolean dealerWin = s == dealer();
        int hb = bonus ? honba : 0;
        int liable = liable(s, r);
        int ronTotal = ScoreResult.ceil100(base * (dealerWin ? 6 : 4));
        if (liable >= 0 && loser < 0) {
            // tsumo on a liable yakuman: the liable player pays it all
            int pay = ronTotal + hb * 300;
            delta[liable] -= pay;
            delta[s] += pay;
        } else if (liable >= 0 && loser != liable) {
            // ron: half from the discarder, half from the liable player
            int half = ronTotal / 2;
            delta[loser] -= ronTotal - half + hb * 300;
            delta[liable] -= half;
            delta[s] += ronTotal + hb * 300;
        } else if (loser >= 0) {
            int pay = ronTotal + hb * 300;
            delta[loser] -= pay;
            delta[s] += pay;
        } else {
            for (int o = 0; o < 4; o++) {
                if (o == s) {
                    continue;
                }
                int mult = dealerWin || o == dealer() ? 2 : 1;
                int pay = ScoreResult.ceil100(base * mult) + hb * 100;
                delta[o] -= pay;
                delta[s] += pay;
            }
        }
        if (bonus) {
            delta[s] += sticks * 1000;
            sticks = 0;
        }
        for (int o = 0; o < 4; o++) {
            scores[o] += delta[o];
        }
        roundWinners |= 1 << s;
        int[] hand = seats[s].hand.clone();
        if (loser >= 0) {
            hand[tile]++;
        }
        return new Result(
                loser >= 0 ? Result.RON : Result.TSUMO, s, loser, tile, r, delta, 0, sorted(hand));
    }

    /** The seat that fed the last set of a big three dragons / big four winds, or -1. */
    private int liable(int s, ScoreResult r) {
        long bits = r.yakuBits();
        boolean big = (bits >> Yaku.DAISANGEN & 1) != 0 || (bits >> Yaku.DAISUUSHII & 1) != 0;
        return big ? pao[s] : -1;
    }

    private void showWin(Result r) {
        boolean ron = r.kind() == Result.RON;
        phase = RESULT;
        timer = 30;
        waitedTicks = 0;
        Arrays.fill(nextReady, false);
        animate(ron ? ACT_RON : ACT_TSUMO, r.winner(), r.winTile());
        listener.cue(ron ? Cue.RON : Cue.TSUMO, r.winner());
        listener.cue(Cue.WIN, r.winner());
    }

    private static int[] sorted(int[] counts) {
        int[] out = new int[Tiles.total(counts)];
        int i = 0;
        for (int k = 0; k < Tiles.KINDS; k++) {
            for (int n = 0; n < counts[k]; n++) {
                out[i++] = k;
            }
        }
        return out;
    }

    @Override
    void exhaustiveDraw() {
        int tenpai = 0;
        int n = 0;
        for (int s = 0; s < 4; s++) {
            if (Shanten.of(seats[s].hand, seats[s].melds.size()) <= 0) {
                tenpai |= 1 << s;
                n++;
            }
        }
        int[] delta = new int[4];
        int nagashi = rules.has(Rules.F_NAGASHI) ? nagashiSeats() : 0;
        if (nagashi != 0) {
            // nagashi mangan: paid like a mangan tsumo, instead of the noten payments
            for (int s = 0; s < 4; s++) {
                if ((nagashi >> s & 1) == 0) {
                    continue;
                }
                for (int o = 0; o < 4; o++) {
                    if (o != s) {
                        int pay = s == dealer() || o == dealer() ? 4000 : 2000;
                        delta[o] -= pay;
                        delta[s] += pay;
                    }
                }
            }
        } else if (n > 0 && n < 4) {
            for (int s = 0; s < 4; s++) {
                delta[s] = (tenpai >> s & 1) != 0 ? 3000 / n : -3000 / (4 - n);
            }
        }
        for (int s = 0; s < 4; s++) {
            scores[s] += delta[s];
        }
        result = new Result(Result.DRAW, -1, -1, nagashi, null, delta, tenpai, new int[0]);
        phase = RESULT;
        timer = 0;
        waitedTicks = 0;
        Arrays.fill(nextReady, false);
        animate(ACT_DRAW_GAME, dealer(), 0);
        listener.cue(Cue.DRAW_GAME, dealer());
    }

    /** Seats whose discards are all terminals and honors, none of them called. */
    private int nagashiSeats() {
        int out = 0;
        for (int s = 0; s < 4; s++) {
            List<Integer> river = seats[s].river;
            boolean ok = !river.isEmpty();
            for (int e : river) {
                if ((e & Seat.RIVER_CALLED) != 0 || !Tiles.orphan(e & 63)) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                out |= 1 << s;
            }
        }
        return out;
    }

    /** Result cards still to show after the current one (double ron). */
    public int pendingResults() {
        return moreResults.size();
    }

    /** A human pressed "next" on the result card. */
    void ready(int s) {
        if (phase == RESULT) {
            nextReady[s] = true;
        }
    }

    public boolean isReady(int s) {
        return nextReady[s];
    }

    @Override
    void nextRound() {
        Result more = moreResults.poll();
        if (more != null) {
            result = more;
            showWin(more);
            return;
        }
        Result r = result;
        if (r == null) {
            return;
        }
        int dealer = dealer();
        boolean renchan =
                switch (r.kind()) {
                    case Result.DRAW -> (r.tenpai() >> dealer & 1) != 0;
                    case Result.ABORT -> true;
                    default -> (roundWinners >> dealer & 1) != 0;
                };
        if (r.kind() == Result.DRAW || r.kind() == Result.ABORT || renchan) {
            honba++;
        } else {
            honba = 0;
        }
        boolean end = false;
        for (int sc : scores) {
            if (sc < 0) {
                end = true;
            }
        }
        int top = 0;
        for (int sc : scores) {
            top = Math.max(top, sc);
        }
        boolean west = rules.south() && rules.has(Rules.F_WEST);
        // in the west rounds the match ends as soon as someone has the target
        if (round > rules.lastRound() && top >= Rules.TARGET) {
            end = true;
        }
        if (!renchan) {
            round++;
        }
        int last = rules.lastRound();
        if (round > last && !(west && round <= 11 && top < Rules.TARGET)) {
            end = true;
        }
        int finalRound = round > last ? 11 : last;
        if (!end && round == finalRound && renchan) {
            boolean dealerTop = true;
            for (int s = 0; s < 4; s++) {
                if (scores[s] > scores[dealer]) {
                    dealerTop = false;
                }
            }
            end = dealerTop && (!west || scores[dealer] >= Rules.TARGET);
        }
        if (end) {
            endMatch();
        } else {
            startRound();
        }
    }

    private void endMatch() {
        for (int s = 0; s < 4; s++) {
            int rank = 0;
            for (int o = 0; o < 4; o++) {
                if (o == s) {
                    continue;
                }
                int so = (o - dealer0 + 4) % 4;
                int ss = (s - dealer0 + 4) % 4;
                if (scores[o] > scores[s] || (scores[o] == scores[s] && so < ss)) {
                    rank++;
                }
            }
            ranks[s] = rank;
        }
        over = true;
        phase = END;
        animate(ACT_END, 0, 0);
        listener.cue(Cue.END, 0);
    }
}
