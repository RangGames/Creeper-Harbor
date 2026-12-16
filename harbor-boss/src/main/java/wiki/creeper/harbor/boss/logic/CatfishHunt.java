package wiki.creeper.harbor.boss.logic;

/** Proposed timing and motion curves for the swamp raft encounter. Times are in server ticks. */
public final class CatfishHunt {
    private CatfishHunt() {}

    public static int windup(int configured, boolean enraged) {
        return Math.max(configured, enraged ? 32 : 42);
    }

    public enum Beat {
        WAIT,
        STRIKE,
        PERFECT,
        CLOSED
    }

    public static int window(boolean enraged) {
        return enraged ? 14 : 18;
    }

    public static Beat beat(long remaining, boolean enraged) {
        if (remaining <= 0) return Beat.CLOSED;
        if (remaining <= 6) return Beat.PERFECT;
        return remaining <= window(enraged) ? Beat.STRIKE : Beat.WAIT;
    }

    public record Pose(double x, double height, double depth) {}

    /**
     * Stay in the water in front of the raft, inside the arena and in the player's field of view.
     */
    public static Pose swim(long tick, boolean enraged) {
        double a = tick * Math.PI / (enraged ? 57 : 84);
        return new Pose(6 * Math.sin(a), 0.22 * Math.sin(4 * a), 12.5 + 1.4 * Math.cos(2 * a));
    }

    public static Pose rush(double fraction, int side) {
        double u = Math.clamp(fraction, 0, 1);
        double lunge = u * u * u;
        return new Pose(side * (3.5 + 2 * Math.sin(Math.PI * u)), 2.1 * lunge, 13 - 2.5 * lunge);
    }

    public static Pose tug(double marker, int side, boolean pulling, long elapsed) {
        double progress = Math.clamp((marker + 1) / 2, 0, 1);
        return new Pose(pulling ? side * 4 : 2.5, .15 * Math.sin(elapsed * .3), 15 - 4 * progress);
    }
}
