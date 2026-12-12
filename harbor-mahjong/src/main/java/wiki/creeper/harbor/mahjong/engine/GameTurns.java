package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Match flow and the own turn of {@link Game} (split for size). */
public abstract class GameTurns extends GameState {

    GameTurns(long seed, GameListener listener, GameSettings settings) {
        super(seed, listener, settings);
    }

    // ------------------------------------------------------------------ match flow

    /** Starts a new match (random first dealer). */
    public void start() {
        Arrays.fill(scores, 25000);
        round = 0;
        honba = 0;
        sticks = 0;
        over = false;
        dealer0 = rng.nextInt(4);
        startRound();
    }

    /** Ends the match without a result (quit). */
    public void abort() {
        phase = IDLE;
        result = null;
    }

    void startRound() {
        for (int i = 0; i < 136; i++) {
            wall[i] = i / 4;
        }
        for (int i = 135; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int t = wall[i];
            wall[i] = wall[j];
            wall[j] = t;
        }
        for (Seat s : seats) {
            s.reset();
        }
        ptr = 14;
        discards = 0;
        Arrays.fill(lastDiscardAt, -1);
        kans = 0;
        doraCount = 1;
        for (int n = 0; n < 13; n++) {
            for (int s = 0; s < 4; s++) {
                seats[(dealer() + s) % 4].hand[wall[ptr++]]++;
            }
        }
        cur = dealer();
        drawn = -1;
        drawnRinshan = false;
        rinshanNext = false;
        anyCall = false;
        lastTile = -1;
        lastSeat = -1;
        riichiPending = 0;
        chankan = false;
        result = null;
        Arrays.fill(nextReady, false);
        phase = DRAW;
        timer = 30;
        animate(ACT_ROUND, dealer(), 0);
        listener.cue(Cue.ROUND, dealer());
    }

    void animate(int action, int seat, int tile) {
        ser = (ser + 1) & 255;
        act = action;
        actSeat = seat;
        actTile = tile;
    }

    public void tick() {
        switch (phase) {
            case DRAW -> {
                if (timer > 0) {
                    timer--;
                } else {
                    draw();
                }
            }
            case TURN, CALLED -> turnTick();
            case REACT -> {
                if (timer > 0) {
                    timer--;
                    return;
                }
                waitedTicks++;
                boolean timeout = humans() >= 2 && waitedTicks > settings.reactTicks();
                resolveReactions(timeout);
            }
            case RESULT -> {
                if (timer > 0) {
                    timer--;
                    return;
                }
                waitedTicks++;
                boolean allReady = true;
                for (int s = 0; s < 4; s++) {
                    if (human[s] && !nextReady[s]) {
                        allReady = false;
                    }
                }
                boolean timeout = humans() >= 2 && waitedTicks > settings.resultTicks();
                if (allReady || timeout) {
                    nextRound();
                }
            }
            default -> {
                // idle / end: waits for start()
            }
        }
    }

    private void turnTick() {
        Seat me = seats[cur];
        if (!human[cur]) {
            if (timer > 0) {
                timer--;
                return;
            }
            Bot.playTurn((Game) this, cur);
            return;
        }
        waitedTicks++;
        if (me.riichi > 0 && phase == TURN && !turnOptions(cur).tsumo()) {
            if (waitedTicks > 12) {
                discard(cur, drawn, false);
            }
            return;
        }
        if (humans() >= 2 && waitedTicks > settings.turnTicks()) {
            int k = drawn >= 0 ? drawn : firstAllowed(cur);
            discard(cur, k, false);
        }
    }

    private int firstAllowed(int s) {
        boolean[] allowed = turnOptions(s).allowed();
        for (int k = Tiles.KINDS - 1; k >= 0; k--) {
            if (allowed[k]) {
                return k;
            }
        }
        for (int k = Tiles.KINDS - 1; k >= 0; k--) {
            if (seats[s].hand[k] > 0) {
                return k;
            }
        }
        return 0;
    }

    private void draw() {
        if (!rinshanNext && remaining() <= 0) {
            exhaustiveDraw();
            return;
        }
        int tile;
        if (rinshanNext) {
            tile = wall[kans - 1];
            drawnRinshan = true;
        } else {
            tile = wall[ptr++];
            drawnRinshan = false;
        }
        rinshanNext = false;
        Seat me = seats[cur];
        me.hand[tile]++;
        me.tempFuriten = false;
        drawn = tile;
        phase = TURN;
        waitedTicks = 0;
        timer = botDelay();
        listener.cue(Cue.DRAW, cur);
    }

    int botDelay() {
        return 10 + rng.nextInt(15);
    }

    // ------------------------------------------------------------------ turn options

    /** Options of {@code s} on its turn ({@link Options.Turn#NONE} when it is not). */
    public Options.Turn turnOptions(int s) {
        if ((phase != TURN && phase != CALLED) || s != cur) {
            return Options.Turn.NONE;
        }
        Seat me = seats[s];
        boolean tsumo = phase == TURN && drawn >= 0 && winScore(s, drawn, true, false) != null;
        boolean[] allowed = new boolean[Tiles.KINDS];
        if (me.riichi > 0) {
            if (drawn >= 0) {
                allowed[drawn] = true;
            }
            return new Options.Turn(tsumo, false, List.of(), allowed);
        }
        boolean[] riichiOk = riichiDiscards(s);
        boolean riichi = false;
        for (boolean b : riichiOk) {
            riichi |= b;
        }
        if (me.riichiMode && riichi) {
            allowed = riichiOk;
        } else {
            boolean anyAllowed = false;
            for (int k = 0; k < Tiles.KINDS; k++) {
                allowed[k] = me.hand[k] > 0 && !me.kuikae(k);
                anyAllowed |= allowed[k];
            }
            if (!anyAllowed) {
                for (int k = 0; k < Tiles.KINDS; k++) {
                    allowed[k] = me.hand[k] > 0;
                }
            }
        }
        List<Integer> kanList = new ArrayList<>(2);
        if (phase == TURN && kans < 4 && remaining() > 0) {
            for (int k = 0; k < Tiles.KINDS && kanList.size() < 2; k++) {
                if (me.hand[k] == 4) {
                    kanList.add(k);
                }
            }
            for (Meld m : me.melds) {
                if (kanList.size() < 2 && m.type() == Meld.Type.PON && me.hand[m.tile()] > 0) {
                    kanList.add(m.tile());
                }
            }
        }
        return new Options.Turn(tsumo, riichi, kanList, allowed);
    }

    /** Discards that leave a ready hand, when riichi may be declared at all. */
    boolean[] riichiDiscards(int s) {
        Seat me = seats[s];
        boolean[] out = new boolean[Tiles.KINDS];
        if (me.riichi > 0 || !me.menzen() || phase != TURN || scores[s] < 1000 || remaining() < 4) {
            return out;
        }
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (me.hand[k] == 0) {
                continue;
            }
            me.hand[k]--;
            out[k] = Shanten.of(me.hand, me.melds.size()) == 0;
            me.hand[k]++;
        }
        return out;
    }

    /** The score {@code s} would get with {@code tile} (null: not a win or no yaku). */
    @Nullable ScoreResult winScore(int s, int tile, boolean tsumo, boolean robbing) {
        Seat me = seats[s];
        int[] hand = me.hand.clone();
        if (!tsumo) {
            hand[tile]++;
        }
        boolean first = !anyCall && me.river.isEmpty();
        WinContext ctx =
                new WinContext(
                        tsumo,
                        seatWind(s),
                        Tiles.EAST,
                        me.riichi,
                        me.ippatsu,
                        tsumo && !drawnRinshan && remaining() == 0,
                        !tsumo && !robbing && remaining() == 0,
                        tsumo && drawnRinshan,
                        robbing,
                        tsumo && first && s == dealer(),
                        tsumo && first && s != dealer(),
                        doraIndicators(),
                        uraIndicators());
        return Scorer.score(hand, me.melds, tile, ctx);
    }

    boolean furiten(int s) {
        Seat me = seats[s];
        if (me.tempFuriten || me.riichiFuriten) {
            return true;
        }
        boolean[] w = waits[s];
        if (w == null) {
            return false;
        }
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (w[k] && me.discarded[k]) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ turn actions

    /** Discards {@code kind} (riichi when {@code riichi}). Callers check the options first. */
    void discard(int s, int kind, boolean riichi) {
        Seat me = seats[s];
        if (me.riichi > 0 && phase == TURN && turnOptions(s).tsumo()) {
            me.riichiFuriten = true;
        }
        boolean first = me.river.isEmpty() && !anyCall;
        me.hand[kind]--;
        me.discarded[kind] = true;
        lastDiscardAt[kind] = ++discards;
        me.river.add(kind | (riichi ? Seat.RIVER_RIICHI : 0));
        me.ippatsu = false;
        me.kuikaeA = -1;
        me.kuikaeB = -1;
        me.riichiMode = false;
        riichiPending = riichi ? (first ? 2 : 1) : 0;
        drawn = -1;
        lastTile = kind;
        lastSeat = s;
        animate(riichi ? ACT_RIICHI : ACT_DISCARD, s, kind);
        listener.cue(Cue.DISCARD, s);
        if (riichi) {
            listener.cue(Cue.RIICHI, s);
        }
        openReactions(false);
    }

    void tsumo(int s) {
        ScoreResult r = winScore(s, drawn, true, false);
        if (r != null) {
            win(s, -1, drawn, r);
        }
    }

    /** Concealed kan of four in hand, or adds to a pon. */
    void kan(int s, int kind) {
        Seat me = seats[s];
        anyCall = true;
        for (Seat x : seats) {
            x.ippatsu = false;
        }
        drawn = -1;
        if (me.hand[kind] == 4) {
            me.hand[kind] = 0;
            me.melds.add(new Meld(Meld.Type.CONCEALED_KAN, kind, s));
            animate(ACT_KAN, s, kind);
            listener.cue(Cue.KAN, s);
            afterKan();
            return;
        }
        for (int i = 0; i < me.melds.size(); i++) {
            Meld m = me.melds.get(i);
            if (m.type() == Meld.Type.PON && m.tile() == kind) {
                me.hand[kind]--;
                me.melds.set(i, new Meld(Meld.Type.OPEN_KAN, kind, m.from()));
                break;
            }
        }
        animate(ACT_KAN, s, kind);
        listener.cue(Cue.KAN, s);
        lastTile = kind;
        lastSeat = s;
        riichiPending = 0;
        openReactions(true);
    }

    void afterKan() {
        kans++;
        doraCount = Math.min(5, doraCount + 1);
        listener.cue(Cue.FLIP, cur);
        rinshanNext = true;
        phase = DRAW;
        timer = 8;
    }
}
