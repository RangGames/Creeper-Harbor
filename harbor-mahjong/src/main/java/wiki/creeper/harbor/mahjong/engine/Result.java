package wiki.creeper.harbor.mahjong.engine;

import org.jspecify.annotations.Nullable;

/**
 * The end of a round, as the result card shows it.
 *
 * @param kind 1 ron, 2 tsumo, 3 exhaustive draw, 4 abortive draw
 * @param winner winning seat (-1 for a draw)
 * @param loser dealt-in seat (-1 for tsumo and draws)
 * @param winTile winning tile (-1 for a draw; the reason ABORT_* for an abortive draw)
 * @param score the hand (null for a draw)
 * @param delta score change per seat
 * @param tenpai bit per seat that was ready at a draw
 * @param winHand the winner's closed tiles including the winning tile, sorted
 */
@SuppressWarnings("ArrayRecordComponent") // internal snapshot, never mutated
public record Result(
        int kind,
        int winner,
        int loser,
        int winTile,
        @Nullable ScoreResult score,
        int[] delta,
        int tenpai,
        int[] winHand) {

    public static final int RON = 1;
    public static final int TSUMO = 2;
    public static final int DRAW = 3;
    public static final int ABORT = 4;

    /** Abortive draw reasons (in {@link #winTile}). */
    public static final int ABORT_NINE = 1;

    public static final int ABORT_WINDS = 2;
    public static final int ABORT_RIICHI = 3;
    public static final int ABORT_KANS = 4;
    public static final int ABORT_TRIPLE_RON = 5;
}
