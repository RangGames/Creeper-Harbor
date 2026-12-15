package wiki.creeper.harbor.boss.logic;

/**
 * Boss posture gauge (proposed): crew actions fill it (harpoon hits, anchors in the safe band,
 * dodges, the deck harpoon gun) and a full gauge opens the weak point. It drains after a short idle
 * spell, so the crew has to press the boss to break it. Pure logic, main thread only.
 */
public final class Posture {

    /**
     * @param decayPerTick drain per tick once idle
     * @param idleTicks ticks after the last gain before it drains
     * @param staggerAt value from which the boss visibly staggers (the snipe threshold)
     */
    public record Rules(double decayPerTick, int idleTicks, double staggerAt) {
        public static final Rules DEFAULT = new Rules(0.03 / 20, 60, 0.8);
    }

    private double value;
    private long lastGain = Long.MIN_VALUE / 2;
    private boolean staggerShown;

    /**
     * Adds to the gauge.
     *
     * @return true if the gauge is now full (the caller opens the weak point and calls {@link
     *     #reset})
     */
    public boolean add(double amount, long now) {
        if (amount <= 0) {
            return false;
        }
        value = Math.min(1.0, value + amount);
        lastGain = now;
        return value >= 1.0;
    }

    /** Drains once idle. */
    public void tick(long now, Rules r) {
        if (now - lastGain >= r.idleTicks() && value > 0) {
            value = Math.max(0, value - r.decayPerTick());
        }
        if (value < r.staggerAt()) {
            staggerShown = false;
        }
    }

    /**
     * True once each time the gauge crosses the stagger line (the caller plays the stagger
     * animation).
     */
    public boolean crossedStagger(Rules r) {
        if (value >= r.staggerAt() && !staggerShown) {
            staggerShown = true;
            return true;
        }
        return false;
    }

    public boolean staggering(Rules r) {
        return value >= r.staggerAt();
    }

    public void reset() {
        value = 0;
        staggerShown = false;
    }

    public double value() {
        return value;
    }
}
