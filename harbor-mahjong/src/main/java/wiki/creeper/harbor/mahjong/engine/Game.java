package wiki.creeper.harbor.mahjong.engine;

import java.util.Arrays;
import java.util.List;

/**
 * One table's match: east-only, four seats, 25000 start (rules of the original datapack). Driven by
 * {@link #tick()} once per server tick; seats without a human are played by {@link Bot}. Not thread
 * safe (main thread).
 */
public final class Game extends GameTurns {

    public Game(long seed, GameListener listener, GameSettings settings) {
        super(seed, listener, settings);
    }

    // ------------------------------------------------------------------ reactions

    @Override
    void openReactions(boolean robbing) {
        chankan = robbing;
        phase = REACT;
        timer = 4;
        waitedTicks = 0;
        boolean any = false;
        for (int s = 0; s < 4; s++) {
            claims[s] = CLAIM_PASS;
            reactOpts[s] = Options.React.NONE;
            waits[s] = null;
            if (s == lastSeat) {
                continue;
            }
            Seat me = seats[s];
            if (Shanten.of(me.hand, me.melds.size()) == 0) {
                waits[s] = Shanten.waits(me.hand, me.melds.size());
            }
            boolean[] w = waits[s];
            boolean ron =
                    w != null
                            && w[lastTile]
                            && !furiten(s)
                            && winScore(s, lastTile, false, robbing) != null;
            boolean pon = false;
            boolean kan = false;
            List<Integer> chi = List.of();
            if (!robbing && remaining() > 0 && me.riichi == 0) {
                pon = me.hand[lastTile] >= 2;
                kan = me.hand[lastTile] >= 3 && kans < 4;
                if (s == (lastSeat + 1) % 4) {
                    chi = Options.chiStarts(me.hand, lastTile);
                }
            }
            Options.React opt = new Options.React(ron, pon, kan, chi);
            reactOpts[s] = opt;
            if (!opt.any()) {
                continue;
            }
            any = true;
            claims[s] = human[s] ? CLAIM_UNDECIDED : BotCalls.react(this, s, opt);
        }
        if (!any) {
            timer = 4;
        }
    }

    /** The options {@code s} still has to answer (NONE once answered). */
    public Options.React reactOptions(int s) {
        if (phase != REACT || claims[s] != CLAIM_UNDECIDED) {
            return Options.React.NONE;
        }
        return reactOpts[s];
    }

    /** A human's answer; returns false when it is not a valid answer now. */
    boolean answer(int s, int claim) {
        if (phase != REACT || claims[s] != CLAIM_UNDECIDED) {
            return false;
        }
        Options.React o = reactOpts[s];
        boolean ok =
                claim == CLAIM_PASS
                        || (claim == CLAIM_RON && o.ron())
                        || (claim == CLAIM_PON && o.pon())
                        || (claim == CLAIM_KAN && o.kan())
                        || (claim >= CLAIM_CHI && o.chi().contains(claim - CLAIM_CHI));
        if (!ok) {
            return false;
        }
        claims[s] = claim;
        if (timer <= 0) {
            resolveReactions(false);
        }
        return true;
    }

    @Override
    void resolveReactions(boolean timeout) {
        if (timeout) {
            for (int s = 0; s < 4; s++) {
                if (claims[s] == CLAIM_UNDECIDED) {
                    claims[s] = CLAIM_PASS;
                }
            }
        }
        // ron: the first claimant after the discarder wins (head bump)
        for (int i = 1; i < 4; i++) {
            int s = (lastSeat + i) % 4;
            if (!reactOpts[s].ron()) {
                continue;
            }
            if (claims[s] == CLAIM_RON) {
                ScoreResult r = winScore(s, lastTile, false, chankan);
                if (r != null) {
                    win(s, lastSeat, lastTile, r);
                    return;
                }
            }
            if (claims[s] == CLAIM_UNDECIDED) {
                return;
            }
        }
        int caller = -1;
        boolean waitCalls = false;
        for (int s = 0; s < 4; s++) {
            int c = claims[s];
            if (c == CLAIM_PON || c == CLAIM_KAN) {
                caller = s;
            } else if (c == CLAIM_UNDECIDED && (reactOpts[s].pon() || reactOpts[s].kan())) {
                waitCalls = true;
            }
        }
        if (caller < 0 && waitCalls) {
            return;
        }
        if (caller < 0) {
            for (int s = 0; s < 4; s++) {
                if (claims[s] >= CLAIM_CHI) {
                    caller = s;
                } else if (claims[s] == CLAIM_UNDECIDED) {
                    return;
                }
            }
        }
        missedWins();
        acceptRiichi();
        if (chankan) {
            chankan = false;
            cur = lastSeat;
            afterKan();
            return;
        }
        if (caller >= 0) {
            call(caller, claims[caller]);
            return;
        }
        cur = (lastSeat + 1) % 4;
        phase = DRAW;
        timer = 4;
    }

    /** Seats that let a winning tile go are furiten (for good after riichi). */
    private void missedWins() {
        for (int s = 0; s < 4; s++) {
            boolean[] w = waits[s];
            if (s == lastSeat || w == null || !w[lastTile]) {
                continue;
            }
            seats[s].tempFuriten = true;
            if (seats[s].riichi > 0) {
                seats[s].riichiFuriten = true;
            }
        }
    }

    private void acceptRiichi() {
        if (riichiPending == 0) {
            return;
        }
        Seat me = seats[lastSeat];
        me.riichi = riichiPending;
        me.riichiAt = discards;
        me.ippatsu = true;
        scores[lastSeat] -= 1000;
        sticks++;
        riichiPending = 0;
        listener.cue(Cue.STICK, lastSeat);
    }

    private void call(int s, int claim) {
        Seat me = seats[s];
        Seat from = seats[lastSeat];
        from.river.set(from.river.size() - 1, from.river.getLast() | Seat.RIVER_CALLED);
        anyCall = true;
        for (Seat x : seats) {
            x.ippatsu = false;
        }
        cur = s;
        drawn = -1;
        waitedTicks = 0;
        timer = botDelay();
        if (claim == CLAIM_KAN) {
            me.hand[lastTile] -= 3;
            me.melds.add(new Meld(Meld.Type.OPEN_KAN, lastTile, lastSeat));
            animate(ACT_KAN, s, lastTile);
            listener.cue(Cue.KAN, s);
            afterKan();
            return;
        }
        if (claim == CLAIM_PON) {
            me.hand[lastTile] -= 2;
            me.melds.add(new Meld(Meld.Type.PON, lastTile, lastSeat));
            me.kuikaeA = lastTile;
            me.kuikaeB = -1;
            animate(ACT_PON, s, lastTile);
            listener.cue(Cue.PON, s);
        } else {
            int start = claim - CLAIM_CHI;
            for (int t = start; t < start + 3; t++) {
                if (t != lastTile) {
                    me.hand[t]--;
                }
            }
            me.melds.add(new Meld(Meld.Type.CHI, start, lastSeat));
            int[] kk = Options.chiKuikae(start, lastTile);
            me.kuikaeA = kk[0];
            me.kuikaeB = kk[1];
            animate(ACT_CHI, s, start);
            listener.cue(Cue.CHI, s);
        }
        phase = CALLED;
    }

    // ------------------------------------------------------------------ round end

    @Override
    void win(int s, int loser, int tile, ScoreResult r) {
        int[] delta = new int[4];
        int base = r.basePoints();
        boolean dealerWin = s == dealer();
        if (loser >= 0) {
            int pay = ScoreResult.ceil100(base * (dealerWin ? 6 : 4)) + honba * 300;
            delta[loser] -= pay;
            delta[s] += pay;
        } else {
            for (int o = 0; o < 4; o++) {
                if (o == s) {
                    continue;
                }
                int mult = dealerWin || o == dealer() ? 2 : 1;
                int pay = ScoreResult.ceil100(base * mult) + honba * 100;
                delta[o] -= pay;
                delta[s] += pay;
            }
        }
        delta[s] += sticks * 1000;
        sticks = 0;
        for (int o = 0; o < 4; o++) {
            scores[o] += delta[o];
        }
        int[] hand = seats[s].hand.clone();
        if (loser >= 0) {
            hand[tile]++;
        }
        result =
                new Result(
                        loser >= 0 ? Result.RON : Result.TSUMO,
                        s,
                        loser,
                        tile,
                        r,
                        delta,
                        0,
                        sorted(hand));
        phase = RESULT;
        timer = 30;
        waitedTicks = 0;
        Arrays.fill(nextReady, false);
        animate(loser >= 0 ? ACT_RON : ACT_TSUMO, s, tile);
        listener.cue(loser >= 0 ? Cue.RON : Cue.TSUMO, s);
        listener.cue(Cue.WIN, s);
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
        if (n > 0 && n < 4) {
            for (int s = 0; s < 4; s++) {
                delta[s] = (tenpai >> s & 1) != 0 ? 3000 / n : -3000 / (4 - n);
                scores[s] += delta[s];
            }
        }
        result = new Result(Result.DRAW, -1, -1, -1, null, delta, tenpai, new int[0]);
        phase = RESULT;
        timer = 0;
        waitedTicks = 0;
        Arrays.fill(nextReady, false);
        animate(ACT_DRAW_GAME, dealer(), 0);
        listener.cue(Cue.DRAW_GAME, dealer());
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
        Result r = result;
        if (r == null) {
            return;
        }
        int dealer = dealer();
        boolean renchan =
                r.kind() == Result.DRAW ? (r.tenpai() >> dealer & 1) != 0 : r.winner() == dealer;
        if (r.kind() == Result.DRAW || renchan) {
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
        if (!renchan) {
            round++;
        }
        if (round >= 4) {
            end = true;
        }
        if (!end && round == 3 && renchan) {
            boolean top = true;
            for (int s = 0; s < 4; s++) {
                if (scores[s] > scores[dealer]) {
                    top = false;
                }
            }
            end = top;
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

    // ------------------------------------------------------------------ human input

    /**
     * The kind in hand slot {@code slot} as the screen lays it out: sorted tiles without the drawn
     * one in slots 0..12, the drawn tile in slot 13. -1 when the slot is empty.
     */
    public int slotKind(int s, int slot) {
        Seat me = seats[s];
        int shownDrawn = phase == TURN && s == cur ? drawn : -1;
        if (slot == 13) {
            return shownDrawn;
        }
        int i = 0;
        for (int k = 0; k < Tiles.KINDS; k++) {
            int n = me.hand[k] - (k == shownDrawn ? 1 : 0);
            for (int r = 0; r < n; r++) {
                if (i++ == slot) {
                    return k;
                }
            }
        }
        return -1;
    }

    /** Discards the tile in a hand slot (riichi when the riichi toggle is on). */
    public boolean discardSlot(int s, int slot) {
        int k = slotKind(s, slot);
        Options.Turn opt = turnOptions(s);
        if (k < 0 || !opt.allowed()[k]) {
            return false;
        }
        Seat me = seats[s];
        boolean riichi = me.riichiMode && riichiDiscards(s)[k];
        discard(s, k, riichi);
        return true;
    }

    public boolean declareTsumo(int s) {
        if (!turnOptions(s).tsumo()) {
            return false;
        }
        tsumo(s);
        return true;
    }

    public boolean toggleRiichi(int s) {
        if (!turnOptions(s).riichi()) {
            return false;
        }
        seats[s].riichiMode = !seats[s].riichiMode;
        return true;
    }

    /** Kan candidate {@code index} (0 or 1) on the own turn. */
    public boolean declareKan(int s, int index) {
        List<Integer> kans = turnOptions(s).kans();
        if (index >= kans.size()) {
            return false;
        }
        kan(s, kans.get(index));
        return true;
    }

    public boolean ron(int s) {
        return answer(s, CLAIM_RON);
    }

    public boolean pon(int s) {
        return answer(s, CLAIM_PON);
    }

    /** Kan on a discard. */
    public boolean callKan(int s) {
        return answer(s, CLAIM_KAN);
    }

    /** Chi option {@code index}. */
    public boolean chi(int s, int index) {
        List<Integer> chi = reactOpts[s].chi();
        if (index >= chi.size()) {
            return false;
        }
        return answer(s, CLAIM_CHI + chi.get(index));
    }

    public boolean pass(int s) {
        return answer(s, CLAIM_PASS);
    }

    /** "Next" on the result card. */
    public void next(int s) {
        ready(s);
    }
}
