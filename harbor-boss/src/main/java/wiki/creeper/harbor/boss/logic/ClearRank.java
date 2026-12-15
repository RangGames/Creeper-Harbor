package wiki.creeper.harbor.boss.logic;

/**
 * Clear rank S–D (proposed): how cleanly a party won. Ship left, counters landed (groggy windows
 * earned), crew knocked down and time taken make up a 0–100 score. Pure logic.
 */
public final class ClearRank {

    public enum Rank {
        S,
        A,
        B,
        C,
        D;

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * @param hullRatio ship durability left (0–1)
     * @param counters groggy windows the crew earned (counters, posture breaks)
     * @param downs times a crew member was knocked down
     * @param timeRatio fight time over the time limit (0–1)
     * @param partySize crew size (downs are weighed per member)
     */
    public record Input(
            double hullRatio, int counters, int downs, double timeRatio, int partySize) {}

    private ClearRank() {}

    /** Score 0–100. */
    public static int score(Input in) {
        double hull = 35 * Math.clamp(in.hullRatio(), 0, 1);
        double counters = 5 * Math.min(in.counters(), 5);
        double downsPer = (double) in.downs() / Math.max(1, in.partySize());
        double clean = Math.max(0, 20 - downsPer * 8);
        double time = 20 * (1 - Math.clamp(in.timeRatio(), 0, 1));
        return (int) Math.round(Math.clamp(hull + counters + clean + time, 0, 100));
    }

    public static Rank rank(int score) {
        if (score >= 85) {
            return Rank.S;
        }
        if (score >= 70) {
            return Rank.A;
        }
        if (score >= 55) {
            return Rank.B;
        }
        if (score >= 40) {
            return Rank.C;
        }
        return Rank.D;
    }
}
