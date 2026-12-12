package wiki.creeper.harbor.mahjong.engine;

import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One table's match: four seats, 25000 start, rules from {@link Rules}. Driven by {@link #tick()}
 * once per server tick; seats without a human are played by {@link Bot}. Not thread safe (main
 * thread).
 */
public final class Game extends GameResults {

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
            ScoreResult rs =
                    w != null && w[lastTile] && !furiten(s)
                            ? winScore(s, lastTile, false, robbing)
                            : null;
            if (ankanRob && (rs == null || (rs.yakuBits() >> Yaku.KOKUSHI & 1) == 0)) {
                rs = null;
                waits[s] = null;
            }
            boolean ron = rs != null;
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
        ankanRob = false;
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
        if (resolveRons()) {
            return;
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
        int abort = abortAfterDiscard();
        if (abort > 0) {
            abortiveDraw(abort);
            return;
        }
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

    /**
     * Rons on the last tile. Without double ron the first claimant after the discarder wins (head
     * bump); with it, every claimant wins, and three claimants abort the round (when abortive draws
     * are on). Returns true when the reactions are over (a win, a draw, or still waiting for an
     * answer).
     */
    private boolean resolveRons() {
        boolean many = rules.has(Rules.F_DOUBLE_RON);
        int[] winners = new int[3];
        ScoreResult[] scored = new ScoreResult[3];
        int n = 0;
        for (int i = 1; i < 4; i++) {
            int s = (lastSeat + i) % 4;
            if (!reactOpts[s].ron()) {
                continue;
            }
            if (claims[s] == CLAIM_UNDECIDED) {
                return true;
            }
            if (claims[s] != CLAIM_RON) {
                continue;
            }
            ScoreResult r = winScore(s, lastTile, false, chankan);
            if (r == null) {
                continue;
            }
            if (!many) {
                win(s, lastSeat, lastTile, r);
                return true;
            }
            winners[n] = s;
            scored[n] = r;
            n++;
        }
        if (n == 0) {
            return false;
        }
        if (n == 3 && rules.abortive()) {
            abortiveDraw(Result.ABORT_TRIPLE_RON);
            return true;
        }
        if (n == 1) {
            win(winners[0], lastSeat, lastTile, scored[0]);
        } else {
            winMany(Arrays.copyOf(winners, n), lastSeat, lastTile, Arrays.copyOf(scored, n));
        }
        return true;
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

    /** Red fives of a pon / open kan: the called tile and the copies from the hand. */
    private void redMeld(int s) {
        int meld = seats[s].melds.size() - 1;
        redCalled(lastSeat, s, meld);
        redLeaves(s, lastTile, false, RED_MELD, meld);
    }

    /** Feeding the last dragon or wind set of a big three / big four makes the feeder liable. */
    private void checkPao(int s) {
        if (!Tiles.honor(lastTile)) {
            return;
        }
        int dragons = 0;
        int winds = 0;
        for (Meld m : seats[s].melds) {
            if (m.type() == Meld.Type.CHI) {
                continue;
            }
            if (Tiles.dragon(m.tile())) {
                dragons++;
            } else if (Tiles.wind(m.tile())) {
                winds++;
            }
        }
        if ((Tiles.dragon(lastTile) && dragons == 3) || (Tiles.wind(lastTile) && winds == 4)) {
            pao[s] = lastSeat;
        }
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
            redMeld(s);
            checkPao(s);
            animate(ACT_KAN, s, lastTile);
            listener.cue(Cue.KAN, s);
            afterKan();
            return;
        }
        if (claim == CLAIM_PON) {
            me.hand[lastTile] -= 2;
            me.melds.add(new Meld(Meld.Type.PON, lastTile, lastSeat));
            redMeld(s);
            checkPao(s);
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
            redCalled(lastSeat, s, me.melds.size() - 1);
            for (int t = start; t < start + 3; t++) {
                if (t != lastTile) {
                    redLeaves(s, t, false, RED_MELD, me.melds.size() - 1);
                }
            }
            int[] kk = Options.chiKuikae(start, lastTile);
            me.kuikaeA = kk[0];
            me.kuikaeB = kk[1];
            animate(ACT_CHI, s, start);
            listener.cue(Cue.CHI, s);
        }
        phase = CALLED;
    }

    /**
     * Coach advice for seat {@code s}: {tile, shanten after it, tiles that help}; null when it is
     * not their discard.
     */
    public int @Nullable [] advice(int s) {
        return Bot.advise(this, s);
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
        int u = redSuit(k);
        if (u >= 0 && redIn(u, RED_HAND, s)) {
            boolean drawnSlot = slot == 13;
            boolean firstCopy = slot == 0 || slotKind(s, slot - 1) != k;
            discardRed = drawnSlot ? drawnRed : !drawnRed && firstCopy;
        }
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
