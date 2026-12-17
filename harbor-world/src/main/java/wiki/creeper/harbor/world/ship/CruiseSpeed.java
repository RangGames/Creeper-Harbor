package wiki.creeper.harbor.world.ship;

/**
 * Optional straight-line assist. Zero means no motion packet, never a command to stop. Position
 * samples gate the assist but do not become a new velocity every tick.
 */
final class CruiseSpeed {
    private double commanded;
    private int missing;

    void reset() {
        commanded = 0;
        missing = 0;
    }

    double next(
            boolean straight,
            boolean moved,
            double forward,
            double top,
            double accel,
            double multiplier) {
        if (!straight || top <= 0 || accel <= 0 || Math.abs(multiplier - 1) < 1e-4) {
            reset();
            return 0;
        }
        // A single missing position update is common. Two can mean a collision.
        if (!moved) {
            if (++missing >= 2) reset();
            return 0;
        }
        missing = 0;
        double target = top * multiplier;
        if (forward < Math.min(top, target) - accel * 2 || forward <= 0) {
            reset();
            return 0;
        }
        if (commanded == 0) {
            // Do not amplify a double movement sample or slow down a boat that is launching.
            if (forward < top - accel || forward > top + accel * 2) return 0;
            if (multiplier < 1 && forward <= target) return 0;
            commanded = forward;
        }
        double step = Math.abs(ShipMath.impulse(accel, multiplier));
        commanded += Math.clamp(target - commanded, -step, step);
        return commanded;
    }
}
