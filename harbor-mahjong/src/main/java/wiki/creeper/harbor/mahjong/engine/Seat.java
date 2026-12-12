package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.List;

/** One seat's state within a round. Engine-internal (main thread). */
public final class Seat {

    /** River entry flag: discarded sideways (riichi declaration). */
    public static final int RIVER_RIICHI = 64;

    /** River entry flag: taken by a call. */
    public static final int RIVER_CALLED = 128;

    final int[] hand = new int[Tiles.KINDS];
    final List<Meld> melds = new ArrayList<>(4);

    /** Kind | {@link #RIVER_RIICHI} | {@link #RIVER_CALLED}. */
    final List<Integer> river = new ArrayList<>(24);

    /** Kinds this seat ever discarded (also those taken by calls): discard furiten. */
    final boolean[] discarded = new boolean[Tiles.KINDS];

    /** 0 none, 1 riichi, 2 double riichi. */
    int riichi;

    boolean ippatsu;

    /** Missed a winning tile since the own last draw. */
    boolean tempFuriten;

    /** Missed a winning tile after riichi: no ron for the rest of the round. */
    boolean riichiFuriten;

    /** Kuikae: kinds that may not be discarded right after a call (-1 none). */
    int kuikaeA = -1;

    int kuikaeB = -1;

    /** Riichi toggle of a human seat before the discard. */
    boolean riichiMode;

    /** {@link GameState#discards} when the riichi was accepted (-1: none). */
    int riichiAt = -1;

    void reset() {
        java.util.Arrays.fill(hand, 0);
        melds.clear();
        river.clear();
        java.util.Arrays.fill(discarded, false);
        riichi = 0;
        ippatsu = false;
        tempFuriten = false;
        riichiFuriten = false;
        kuikaeA = -1;
        kuikaeB = -1;
        riichiMode = false;
        riichiAt = -1;
    }

    public int[] hand() {
        return hand;
    }

    public List<Meld> melds() {
        return melds;
    }

    public List<Integer> river() {
        return river;
    }

    public int riichi() {
        return riichi;
    }

    public int handCount() {
        return Tiles.total(hand);
    }

    public boolean menzen() {
        for (Meld m : melds) {
            if (m.open()) {
                return false;
            }
        }
        return true;
    }

    /** Open melds (riichi bots treat three as a threat). */
    public int openMelds() {
        int n = 0;
        for (Meld m : melds) {
            if (m.open()) {
                n++;
            }
        }
        return n;
    }

    boolean kuikae(int kind) {
        return kind == kuikaeA || kind == kuikaeB;
    }
}
