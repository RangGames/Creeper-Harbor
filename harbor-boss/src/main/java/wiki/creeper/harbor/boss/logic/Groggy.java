package wiki.creeper.harbor.boss.logic;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef;

/**
 * Groggy window after a countered pattern (proposed, {@link BossDef.Counter}). Pure logic with tick
 * numbers: while it lasts the boss starts no patterns and its weak point stays open.
 */
public final class Groggy {

    private long until = -1;
    private BossDef.@Nullable CounterBy cause;

    /**
     * Starts (or lengthens) the window.
     *
     * @return true if the boss was not groggy before (a fresh stagger)
     */
    public boolean start(long now, int ticks, BossDef.CounterBy by) {
        boolean fresh = !active(now);
        until = Math.max(until, now + Math.max(1, ticks));
        cause = by;
        return fresh;
    }

    public boolean active(long now) {
        return until >= 0 && now < until;
    }

    /**
     * Reports the end of the window once.
     *
     * @return true on the first call at or after the window ends
     */
    public boolean ended(long now) {
        if (until >= 0 && now >= until) {
            until = -1;
            return true;
        }
        return false;
    }

    /** Ends it at once (final tug-of-war, encounter end). */
    public void clear() {
        until = -1;
        cause = null;
    }

    /** Tick the window ends (−1 if not groggy). */
    public long until() {
        return until;
    }

    /** How the boss was countered into the current or last window (null if never). */
    public BossDef.@Nullable CounterBy cause() {
        return cause;
    }

    /**
     * anchors_hold: whether the anchors held long enough.
     *
     * @param heldTicks telegraph ticks with every raised line in the safe band (and at least one)
     * @param totalTicks the telegraph's length
     * @param hold required share (0-1)
     */
    public static boolean held(int heldTicks, long totalTicks, double hold) {
        return totalTicks > 0 && heldTicks > 0 && heldTicks >= hold * totalTicks;
    }
}
