package wiki.creeper.harbor.mahjong.engine;

/**
 * Tile kinds 0..33: 0-8 characters, 9-17 circles, 18-26 bamboo, 27-30 winds (east, south, west,
 * north), 31-33 dragons (white, green, red). The order matches the tile atlas of the shader.
 */
public final class Tiles {

    public static final int KINDS = 34;
    public static final int EAST = 27;
    public static final int SOUTH = 28;
    public static final int WHITE = 31;
    public static final int GREEN = 32;
    public static final int RED = 33;

    /** Kokushi tiles: terminals and honors. */
    static final int[] ORPHANS = {0, 8, 9, 17, 18, 26, 27, 28, 29, 30, 31, 32, 33};

    private Tiles() {}

    public static boolean honor(int k) {
        return k >= 27;
    }

    /** 1 or 9 of a suit. */
    public static boolean terminal(int k) {
        return k < 27 && (k % 9 == 0 || k % 9 == 8);
    }

    public static boolean orphan(int k) {
        return honor(k) || terminal(k);
    }

    public static boolean simple(int k) {
        return !orphan(k);
    }

    public static boolean dragon(int k) {
        return k >= 31;
    }

    public static boolean wind(int k) {
        return k >= 27 && k <= 30;
    }

    /** Suit 0..2, or 3 for honors. */
    public static int suit(int k) {
        return k < 27 ? k / 9 : 3;
    }

    /** Number 0..8 within a suit (-1 for honors). */
    public static int number(int k) {
        return k < 27 ? k % 9 : -1;
    }

    /** Bamboo 2, 3, 4, 6, 8 and green dragon (all-green). */
    public static boolean green(int k) {
        return k == 19 || k == 20 || k == 21 || k == 23 || k == 25 || k == GREEN;
    }

    /** The dora a dora indicator points at. */
    public static int doraOf(int indicator) {
        if (indicator < 27) {
            int base = indicator / 9 * 9;
            return base + (indicator - base + 1) % 9;
        }
        if (indicator <= 30) {
            return 27 + (indicator - 27 + 1) % 4;
        }
        return 31 + (indicator - 31 + 1) % 3;
    }

    /** Total tiles in a count array. */
    public static int total(int[] counts) {
        int n = 0;
        for (int c : counts) {
            n += c;
        }
        return n;
    }
}
