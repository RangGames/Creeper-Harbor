package wiki.creeper.harbor.mahjong.engine;

import java.util.List;

/**
 * The 340 bytes the shader reads (layout = the {@code DB_*} defines of {@code mj_draw.fsh}), seen
 * from one seat: that seat is at the bottom (position 0, then right, top, left) and the other hands
 * are hidden.
 */
public final class Screen {

    public static final int SIZE = 340;

    static final int SER = 1;
    static final int ACT = 2;
    static final int ACTP = 3;
    static final int ACTK = 4;
    static final int PH = 5;
    static final int CUR = 6;
    static final int DLR = 7;
    static final int RND = 8;
    static final int HB = 9;
    static final int KYO = 10;
    static final int REM = 11;
    static final int NDORA = 12;
    static final int DORA = 13;
    static final int OPT = 18;
    static final int NCHI = 19;
    static final int CHI = 20;
    static final int KAN = 23;
    static final int FLAGS = 25;
    static final int ALLOW = 26;
    static final int DRAWN = 31;
    static final int HAND = 32;
    static final int RIICHI = 66;
    static final int SCORE = 70;
    static final int HCNT = 78;
    static final int RLEN = 82;
    static final int RIVER = 86;
    static final int RSZ = 24;
    static final int MELD = 182;
    static final int RES = 214;
    static final int WIN = 215;
    static final int LOSE = 216;
    static final int HAN = 217;
    static final int FU = 218;
    static final int YM = 219;
    static final int YB = 220;
    static final int DORAN = 226;
    static final int URAN = 227;
    static final int DELTA = 228;
    static final int TEN = 236;
    static final int WTILE = 237;
    static final int URA = 238;
    static final int RANK = 243;
    static final int WHAND = 256;

    /** Per suit: red five place (type * 4 + viewer-relative seat, 0 hidden), then its index. */
    static final int RED = 272;

    /** Suits whose red five is in the winning hand on the result card. */
    static final int WRED = 278;

    static final int CK = 338;

    public static final int OPT_TSUMO = 1;
    public static final int OPT_RON = 2;
    public static final int OPT_RIICHI = 4;
    public static final int OPT_PON = 8;
    public static final int OPT_KAN = 16;
    public static final int OPT_KAN2 = 32;
    public static final int OPT_CHI = 64;
    public static final int OPT_PASS = 128;

    public static final int F_RIICHI_MODE = 1;
    public static final int F_MY_TURN = 2;
    public static final int F_REACT = 4;
    public static final int F_GAME_OVER = 8;
    public static final int F_QUIT_CONFIRM = 16;
    public static final int F_RUNNING = 32;

    private Screen() {}

    /**
     * @param viewer the seat at the bottom
     * @param quitConfirm the viewer pressed quit once
     */
    public static byte[] encode(Game g, int viewer, boolean quitConfirm) {
        int[] b = new int[SIZE];
        int v = viewer;
        b[SER] = g.ser;
        b[ACT] = g.act;
        b[ACTP] = rel(g.actSeat, v);
        b[ACTK] = g.actTile;
        b[PH] = g.phase;
        b[CUR] = rel(g.cur, v);
        b[DLR] = rel(g.dealer(), v);
        b[RND] = g.round;
        b[HB] = g.honba;
        b[KYO] = g.sticks;
        b[REM] = Math.clamp(g.remaining(), 0, 255);
        b[NDORA] = g.running() || g.phase == Game.END ? g.doraCount : 0;
        List<Integer> dora = g.doraIndicators();
        for (int i = 0; i < 5; i++) {
            b[DORA + i] = g.phase != Game.IDLE && i < dora.size() ? dora.get(i) : 255;
        }
        boolean human = g.human(v);
        Options.Turn turn = human ? g.turnOptions(v) : Options.Turn.NONE;
        Options.React react = human ? g.reactOptions(v) : Options.React.NONE;
        boolean myTurn = human && (g.phase == Game.TURN || g.phase == Game.CALLED) && g.cur == v;
        int opt = 0;
        b[KAN] = 255;
        b[KAN + 1] = 255;
        for (int i = 0; i < 3; i++) {
            b[CHI + i] = 255;
        }
        if (myTurn) {
            if (turn.tsumo()) {
                opt |= OPT_TSUMO;
            }
            if (turn.riichi()) {
                opt |= OPT_RIICHI;
            }
            List<Integer> kans = turn.kans();
            if (!kans.isEmpty()) {
                opt |= OPT_KAN;
                b[KAN] = kans.get(0);
            }
            if (kans.size() > 1) {
                opt |= OPT_KAN2;
                b[KAN + 1] = kans.get(1);
            }
        }
        if (react.any()) {
            if (react.ron()) {
                opt |= OPT_RON;
            }
            if (react.pon()) {
                opt |= OPT_PON;
            }
            if (react.kan()) {
                opt |= OPT_KAN;
                b[KAN] = g.lastTile;
            }
            List<Integer> chi = react.chi();
            if (!chi.isEmpty()) {
                opt |= OPT_CHI;
            }
            b[NCHI] = chi.size();
            for (int i = 0; i < chi.size() && i < 3; i++) {
                b[CHI + i] = chi.get(i);
            }
            opt |= OPT_PASS;
        }
        b[OPT] = opt;
        Seat me = g.seats[v];
        int flags = 0;
        if (me.riichiMode && myTurn) {
            flags |= F_RIICHI_MODE;
        }
        if (myTurn) {
            flags |= F_MY_TURN;
            boolean[] allowed = turn.allowed();
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (allowed[k]) {
                    b[ALLOW + k / 8] |= 1 << (k % 8);
                }
            }
        }
        if (react.any()) {
            flags |= F_REACT;
        }
        if (g.phase == Game.END) {
            flags |= F_GAME_OVER;
        }
        if (quitConfirm) {
            flags |= F_QUIT_CONFIRM;
        }
        if (g.running()) {
            flags |= F_RUNNING;
        }
        b[FLAGS] = flags;
        b[DRAWN] = g.phase == Game.TURN && g.cur == v && g.drawn >= 0 ? g.drawn : 255;
        for (int k = 0; k < Tiles.KINDS; k++) {
            b[HAND + k] = me.hand[k];
        }
        for (int s = 0; s < 4; s++) {
            int pl = rel(s, v);
            Seat o = g.seats[s];
            b[RIICHI + pl] = o.riichi;
            putScore(b, SCORE + 2 * pl, g.scores[s]);
            b[HCNT + pl] = o.handCount();
            b[RLEN + pl] = Math.min(o.river.size(), 255);
            for (int i = 0; i < RSZ; i++) {
                b[RIVER + RSZ * pl + i] = i < o.river.size() ? o.river.get(i) : 255;
            }
            for (int j = 0; j < o.melds.size() && j < 4; j++) {
                Meld m = o.melds.get(j);
                b[MELD + 8 * pl + 2 * j] = rel(m.from(), s) * 8 + m.type().code;
                b[MELD + 8 * pl + 2 * j + 1] = m.tile();
            }
        }
        for (int u = 0; u < 3; u++) {
            int loc = g.redLoc[u];
            int type = loc / 4;
            int seat = loc % 4;
            if (type == GameState.RED_WALL || (type == GameState.RED_HAND && seat != v)) {
                continue;
            }
            b[RED + 2 * u] = type * 4 + rel(seat, v);
            b[RED + 2 * u + 1] =
                    type == GameState.RED_HAND ? (g.drawnRed && g.drawn >= 0 ? 1 : 0) : g.redIdx[u];
        }
        result(g, v, b);
        if (g.phase == Game.END) {
            for (int s = 0; s < 4; s++) {
                b[RANK + rel(s, v)] = g.ranks[s];
            }
        }
        int sum = 0;
        for (int i = 0; i < CK; i++) {
            sum += b[i] & 255;
        }
        sum &= 65535;
        b[CK] = sum & 255;
        b[CK + 1] = sum >> 8;
        byte[] out = new byte[SIZE];
        for (int i = 0; i < SIZE; i++) {
            out[i] = (byte) b[i];
        }
        return out;
    }

    private static void result(Game g, int v, int[] b) {
        Result r = g.result;
        b[WIN] = 255;
        b[LOSE] = 255;
        b[WTILE] = 255;
        for (int i = 0; i < 5; i++) {
            b[URA + i] = 255;
        }
        for (int i = 0; i < 14; i++) {
            b[WHAND + i] = 255;
        }
        for (int s = 0; s < 4; s++) {
            putScore(b, DELTA + 2 * rel(s, v), 0);
        }
        if (r == null || g.phase != Game.RESULT) {
            return;
        }
        b[RES] = r.kind();
        for (int s = 0; s < 4; s++) {
            putScore(b, DELTA + 2 * rel(s, v), r.delta()[s]);
            if ((r.tenpai() >> s & 1) != 0) {
                b[TEN] |= 1 << rel(s, v);
            }
        }
        if (r.kind() == Result.DRAW) {
            // nagashi mangan seats, as viewer-relative bits
            int m = 0;
            for (int s = 0; s < 4; s++) {
                if ((Math.max(r.winTile(), 0) >> s & 1) != 0) {
                    m |= 1 << rel(s, v);
                }
            }
            b[WTILE] = m;
        } else if (r.kind() == Result.ABORT) {
            b[WTILE] = r.winTile();
        }
        if (r.winner() >= 0) {
            b[WIN] = rel(r.winner(), v);
        }
        if (r.loser() >= 0) {
            b[LOSE] = rel(r.loser(), v);
        }
        ScoreResult sc = r.score();
        if (sc == null) {
            return;
        }
        b[HAN] = Math.min(sc.han(), 255);
        b[FU] = sc.fu();
        b[YM] = sc.yakuman();
        long lo = sc.yakuBits() & 0x1FFFFF;
        long hi = sc.yakuBits() >>> 21 & 0x3FFFFF;
        for (int i = 0; i < 3; i++) {
            b[YB + i] = (int) (lo >>> (8 * i) & 255);
            b[YB + 3 + i] = (int) (hi >>> (8 * i) & 255);
        }
        b[DORAN] = sc.dora();
        b[URAN] = sc.ura();
        b[WTILE] = r.winTile();
        if (g.seats[r.winner()].riichi > 0) {
            List<Integer> ura = g.uraIndicators();
            for (int i = 0; i < ura.size() && i < 5; i++) {
                b[URA + i] = ura.get(i);
            }
        }
        for (int u = 0; u < 3; u++) {
            boolean inHand = g.redIn(u, GameState.RED_HAND, r.winner());
            boolean ronTile =
                    r.kind() == Result.RON
                            && GameState.redSuit(r.winTile()) == u
                            && g.redIn(u, GameState.RED_RIVER, r.loser())
                            && g.redIdx[u] == g.seats[r.loser()].river.size() - 1;
            if (inHand || ronTile) {
                b[WRED] |= 1 << u;
            }
        }
        int[] hand = r.winHand();
        for (int i = 0; i < hand.length && i < 14; i++) {
            b[WHAND + i] = hand[i];
        }
    }

    private static int rel(int seat, int viewer) {
        return (seat - viewer + 4) % 4;
    }

    /** Points / 100 + 1000, little endian. */
    private static void putScore(int[] b, int at, int points) {
        int q = Math.floorDiv(points, 100) + 1000;
        b[at] = q & 255;
        b[at + 1] = q >> 8 & 255;
    }
}
