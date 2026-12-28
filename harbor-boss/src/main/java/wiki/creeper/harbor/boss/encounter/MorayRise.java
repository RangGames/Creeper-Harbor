package wiki.creeper.harbor.boss.encounter;

/** Vertical travel for the exposed wreck moray, independent of its swim and attack timing. */
final class MorayRise {
    static final int PERIOD = 2;
    // The head starts near Y=28.1. The wreck's central rail reaches Y=32.5 in front of the crew.
    // Keep each step smaller than half the scaled head height (0.45 * 2.1 / 2).
    private static final double LIFT = 5.25;
    private static final int STEPS = 12;

    private int step;
    private long resumeAt;

    double offset() {
        return LIFT * step / STEPS;
    }

    boolean advance(long now, boolean exposed) {
        if (now < resumeAt || now % PERIOD != 0) return false;
        int next = Math.clamp(step + (exposed ? 1 : -1), 0, STEPS);
        if (next == step) return false;
        step = next;
        return true;
    }

    /** A dive or a new rig starts at water level. Let the existing return complete first. */
    void reset(long resumeAt) {
        this.resumeAt = resumeAt;
        step = 0;
    }
}
