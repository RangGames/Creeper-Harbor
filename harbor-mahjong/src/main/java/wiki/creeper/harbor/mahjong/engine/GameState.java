package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.jspecify.annotations.Nullable;

/** Fields and queries of {@link Game} (split for size). */
public abstract class GameState {

    public static final int IDLE = 0;
    public static final int DRAW = 2;
    public static final int TURN = 3;
    public static final int CALLED = 4;
    public static final int REACT = 5;
    public static final int RESULT = 6;
    public static final int END = 7;

    /** Shader action codes (byte ACT). */
    public static final int ACT_DISCARD = 1;

    public static final int ACT_PON = 2;
    public static final int ACT_CHI = 3;
    public static final int ACT_KAN = 4;
    public static final int ACT_RIICHI = 5;
    public static final int ACT_RON = 6;
    public static final int ACT_TSUMO = 7;
    public static final int ACT_DRAW_GAME = 8;
    public static final int ACT_ROUND = 9;
    public static final int ACT_END = 11;

    static final int CLAIM_UNDECIDED = -2;
    static final int CLAIM_PASS = -1;
    static final int CLAIM_RON = 100;
    static final int CLAIM_PON = 101;
    static final int CLAIM_KAN = 102;
    static final int CLAIM_CHI = 200;

    final Random rng;
    final GameListener listener;
    final GameSettings settings;
    final Seat[] seats = {new Seat(), new Seat(), new Seat(), new Seat()};
    final boolean[] human = new boolean[4];
    final BotLevel[] levels = {BotLevel.NORMAL, BotLevel.NORMAL, BotLevel.NORMAL, BotLevel.NORMAL};

    /** Discards so far this round, and per kind the count at its latest discard (-1: none). */
    int discards;

    final int[] lastDiscardAt = new int[Tiles.KINDS];

    // match
    final int[] scores = new int[4];
    int round;
    int honba;
    int sticks;
    int dealer0;
    boolean over;

    // round
    int[] wall = new int[136];
    int ptr;
    int kans;
    int doraCount;
    int phase = IDLE;
    int cur;
    int timer;
    int drawn = -1;
    boolean drawnRinshan;
    boolean rinshanNext;
    boolean anyCall;
    int lastTile = -1;
    int lastSeat = -1;
    int riichiPending;
    boolean chankan;
    final Options.React[] reactOpts = new Options.React[4];
    final int[] claims = new int[4];
    final boolean[][] waits = new boolean[4][];
    int waitedTicks;
    final boolean[] nextReady = new boolean[4];
    @Nullable Result result;
    int[] ranks = {0, 1, 2, 3};

    // animation (bytes SER, ACT, ACTP, ACTK)
    int ser;
    int act;
    int actSeat;
    int actTile;

    GameState(long seed, GameListener listener, GameSettings settings) {
        this.rng = new Random(seed);
        this.listener = listener;
        this.settings = settings;
        Arrays.fill(reactOpts, Options.React.NONE);
    }

    // ------------------------------------------------------------------ queries

    public int phase() {
        return phase;
    }

    public boolean running() {
        return phase != IDLE && phase != END;
    }

    public boolean over() {
        return over;
    }

    public Seat seat(int s) {
        return seats[s];
    }

    public int score(int s) {
        return scores[s];
    }

    public int dealer() {
        return (dealer0 + round) % 4;
    }

    public int current() {
        return cur;
    }

    public int round() {
        return round;
    }

    public int honba() {
        return honba;
    }

    public int sticks() {
        return sticks;
    }

    /** Live wall tiles left. */
    public int remaining() {
        return 136 - ptr - kans;
    }

    public int drawn() {
        return drawn;
    }

    public @Nullable Result result() {
        return result;
    }

    public int rank(int s) {
        return ranks[s];
    }

    public List<Integer> doraIndicators() {
        List<Integer> out = new ArrayList<>(doraCount);
        for (int i = 0; i < doraCount; i++) {
            out.add(wall[4 + 2 * i] & WALL_KIND);
        }
        return out;
    }

    List<Integer> uraIndicators() {
        List<Integer> out = new ArrayList<>(doraCount);
        for (int i = 0; i < doraCount; i++) {
            out.add(wall[5 + 2 * i] & WALL_KIND);
        }
        return out;
    }

    Rules rules = Rules.DEFAULT;

    /** Per seat, who must pay for their big three dragons / big four winds (-1: nobody). */
    final int[] pao = {-1, -1, -1, -1};

    /** The reactions are on a concealed kan: only thirteen orphans may ron. */
    boolean ankanRob;

    /** Wall entry flag: the red copy of a five. */
    static final int WALL_RED = 64;

    static final int WALL_KIND = 63;

    /** Red five places: wall (or dead wall), or type * 4 + seat for these types. */
    static final int RED_WALL = 0;

    static final int RED_HAND = 1;
    static final int RED_RIVER = 2;
    static final int RED_MELD = 3;

    /** Where the red five of each suit (man, pin, sou) is. */
    final int[] redLoc = new int[3];

    /** River index (river) or meld index (meld) of the red five. */
    final int[] redIdx = new int[3];

    /** The tile just drawn is a red five. */
    boolean drawnRed;

    /** The next discard is the red copy (a human picked that tile). */
    boolean discardRed;

    /** Suit of a five (0 man, 1 pin, 2 sou), or -1. */
    static int redSuit(int kind) {
        return kind == 4 ? 0 : kind == 13 ? 1 : kind == 22 ? 2 : -1;
    }

    boolean redIn(int suit, int type, int seat) {
        return redLoc[suit] == type * 4 + seat;
    }

    /**
     * After seat {@code s} lost a copy of {@code kind} from the hand: the red five goes along when
     * asked for or when it was the last copy.
     */
    void redLeaves(int s, int kind, boolean prefer, int type, int idx) {
        int u = redSuit(kind);
        if (u < 0 || !redIn(u, RED_HAND, s)) {
            return;
        }
        if (prefer || seats[s].hand[kind] == 0) {
            redLoc[u] = type * 4 + s;
            redIdx[u] = idx;
        }
    }

    /** A call takes the last discard: a red five there goes into the new meld. */
    void redCalled(int from, int s, int meld) {
        int u = redSuit(lastTile);
        if (u >= 0 && redIn(u, RED_RIVER, from) && redIdx[u] == seats[from].river.size() - 1) {
            redLoc[u] = RED_MELD * 4 + s;
            redIdx[u] = meld;
        }
    }

    /** Red fives counted for seat {@code s} winning (a ron also takes the discarded one). */
    int akaOf(int s, boolean ron) {
        int n = 0;
        for (int u = 0; u < 3; u++) {
            if (redIn(u, RED_HAND, s) || redIn(u, RED_MELD, s)) {
                n++;
            } else if (ron
                    && lastSeat >= 0
                    && redIn(u, RED_RIVER, lastSeat)
                    && redIdx[u] == seats[lastSeat].river.size() - 1
                    && redSuit(lastTile) == u) {
                n++;
            }
        }
        return n;
    }

    /** Seats that won this round (several on a double ron). */
    int roundWinners;

    /** Further result cards of a double ron, shown in turn. */
    final java.util.ArrayDeque<Result> moreResults = new java.util.ArrayDeque<>();

    /** Rules for the next match (takes effect at {@link GameTurns#start}). */
    public void setRules(Rules rules) {
        this.rules = rules;
    }

    /** Wind of the round: east for rounds 0-3, south 4-7, west 8-11. */
    public int roundWind() {
        return Tiles.EAST + Math.min(round / 4, 2);
    }

    public Rules rules() {
        return rules;
    }

    /** How well the bots play (all bot seats). */
    public void setBotLevel(BotLevel level) {
        java.util.Arrays.fill(levels, level);
    }

    public void setBotLevel(int s, BotLevel level) {
        levels[s] = level;
    }

    public BotLevel botLevel(int s) {
        return levels[s];
    }

    public boolean human(int s) {
        return human[s];
    }

    /** Hands a seat to a human (true) or a bot (false). */
    public void setHuman(int s, boolean on) {
        human[s] = on;
        if (!on && phase == REACT && claims[s] == CLAIM_UNDECIDED) {
            // a bot takes over a pending answer
            claims[s] = BotCalls.react((Game) this, s, reactOpts[s]);
        }
    }

    int humans() {
        int n = 0;
        for (boolean h : human) {
            if (h) {
                n++;
            }
        }
        return n;
    }

    int seatWind(int s) {
        return Tiles.EAST + (s - dealer() + 4) % 4;
    }

    abstract void openReactions(boolean robbing);

    abstract void resolveReactions(boolean timeout);

    abstract void win(int s, int loser, int tile, ScoreResult r);

    abstract void exhaustiveDraw();

    abstract void nextRound();
}
