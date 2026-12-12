package wiki.creeper.harbor.mahjong.engine;

/**
 * A scored win.
 *
 * @param han han including dora (13 for a counted yakuman)
 * @param fu rounded fu (0 for yakuman)
 * @param yakuman number of yakuman (0 for a normal hand)
 * @param yakuBits {@link Yaku} bits
 * @param dora dora count (red fives are not used)
 * @param ura ura dora count
 * @param basePoints base points: ron pays 4× (dealer 6×), rounded up to 100
 */
public record ScoreResult(
        int han, int fu, int yakuman, long yakuBits, int dora, int ura, int basePoints) {

    public static int basePoints(int han, int fu, int yakuman) {
        if (yakuman > 0) {
            return 8000 * yakuman;
        }
        if (han >= 13) {
            return 8000;
        }
        if (han >= 11) {
            return 6000;
        }
        if (han >= 8) {
            return 4000;
        }
        if (han >= 6) {
            return 3000;
        }
        if (han >= 5) {
            return 2000;
        }
        return Math.min(2000, fu << (han + 2));
    }

    /** Rounds up to the next 100. */
    public static int ceil100(int points) {
        return (points + 99) / 100 * 100;
    }
}
