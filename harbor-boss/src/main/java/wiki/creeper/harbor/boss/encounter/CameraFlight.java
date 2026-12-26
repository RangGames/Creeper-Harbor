package wiki.creeper.harbor.boss.encounter;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.rig.Vec3;

/** One spectator's camera route. Only the active encounter tick can advance it. */
final class CameraFlight {
    private static final int START_DELAY = 2;
    private static final int STEP = 3;
    private static final int DISPLAY_LIMIT = 59;

    record Pose(Vec3 position, float yaw, float pitch) {}

    record Segment(Pose target, int ticks) {}

    private final Pose from;
    private final Pose to;
    private final long until;
    private final int travel;
    private long next;
    private int sent;
    private boolean cancelled;

    CameraFlight(Pose from, Pose to, long start, int ticks) {
        this.from = from;
        this.to = to;
        // A zero-duration shot is the stationary tug-of-war view, held until release.
        until = ticks == 0 ? Long.MAX_VALUE : start + ticks;
        next = start + START_DELAY;
        // Preserve the old display's travel time and its hold at the destination.
        travel = from.equals(to) ? 0 : Math.clamp(ticks - START_DELAY, 0, DISPLAY_LIMIT);
    }

    boolean expired(long now) {
        return cancelled || now >= until;
    }

    void cancel() {
        cancelled = true;
    }

    /** Send the end of a short segment, leaving the display to interpolate just that segment. */
    @Nullable Segment advance(long now) {
        if (expired(now) || now < next || sent == travel) return null;
        int ticks = Math.min(STEP, travel - sent);
        sent += ticks;
        next = now + ticks;
        double f = (double) sent / travel;
        double yaw = (to.yaw() - from.yaw()) % 360.0;
        if (yaw > 180) yaw -= 360;
        if (yaw < -180) yaw += 360;
        Pose target =
                new Pose(
                        sent == travel
                                ? to.position()
                                : Vec3.lerp(from.position(), to.position(), f),
                        (float) (from.yaw() + yaw * f),
                        (float) (from.pitch() + (to.pitch() - from.pitch()) * f));
        return new Segment(target, ticks);
    }
}
