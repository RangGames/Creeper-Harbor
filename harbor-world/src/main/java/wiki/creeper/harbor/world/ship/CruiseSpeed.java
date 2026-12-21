package wiki.creeper.harbor.world.ship;

/**
 * Optional straight-line assist. Zero means no motion packet, never a command to stop. Position
 * samples gate the assist but do not become a new velocity every tick.
 */
final class CruiseSpeed {
    private double commanded;
    private int missing;

    private int straightTicks;

    // Vanilla water drag retains 90% of horizontal speed before the next paddle impulse.
    static double waterSpeed(double accel) {
        return accel / (1.0 - 0.90);
    }

    int boostPercent() {
        return Math.max(0, straightTicks - 60) / 4;
    }

    double update(
            boolean straight,
            boolean moved,
            boolean storm,
            double forward,
            double accel,
            double multiplier) {
        if (!straight || storm) straightTicks = 0;
        else if (moved) straightTicks = Math.min(100, straightTicks + 1);
        return next(straight, moved, forward, waterSpeed(accel), accel, multiplier * bonus());
    }

    double bonus() {
        return 1 + Math.max(0, straightTicks - 60) * 0.0025;
    }

    void reset() {
        straightTicks = 0;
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
        if (!straight || top <= 0 || accel <= 0) {
            reset();
            return 0;
        }
        // A single missing position update is common. Two can mean a collision.
        if (!moved) {
            if (++missing >= 2) reset();
            return 0;
        }
        missing = 0;
        if (Math.abs(multiplier - 1) < 1e-4) {
            commanded = 0;
            return 0;
        }
        double target = top * multiplier;
        if (forward < Math.min(top, target) - accel * 2 || forward <= 0) {
            reset();
            return 0;
        }
        if (commanded == 0) {
            // Do not amplify a double movement sample or slow down a boat that is launching.
            if (forward < top - accel || forward > top + accel * 2) return 0;
            if (multiplier < 1 && forward <= target) return 0;
            if (multiplier > 1 && forward < top - accel * 0.25) return 0;
            commanded = multiplier > 1 ? Math.clamp(forward, top, target) : forward;
        }
        double step = Math.abs(ShipMath.impulse(accel, multiplier));
        commanded += Math.clamp(target - commanded, -step, step);
        return commanded;
    }
}
