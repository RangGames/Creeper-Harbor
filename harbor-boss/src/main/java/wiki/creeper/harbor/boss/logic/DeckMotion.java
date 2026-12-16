package wiki.creeper.harbor.boss.logic;

/**
 * Pose of a moving deck (proposed): a gentle bob and sway on the waves, plus tilts (a tentacle
 * pulling one side down), spins (a whirlpool turning the ship) and jolts (the boss ramming it).
 * Angles are degrees, heave is blocks. {@link #at} is the pose on a tick; {@link Pose#toWorld} and
 * {@link Pose#toLocal} map deck-local offsets (relative to the pivot) to world offsets and back.
 * Pure logic.
 */
public final class DeckMotion {

    /**
     * @param heave vertical offset (blocks)
     * @param roll rotation about the deck's length (z axis): positive lowers the +x side
     * @param pitch rotation about the width (x axis): positive raises the bow (−z)
     * @param yaw rotation about the vertical axis
     */
    public record Pose(double heave, double roll, double pitch, double yaw) {

        public static final Pose REST = new Pose(0, 0, 0, 0);

        /** Deck-local offset → world offset from the pivot (yaw · pitch · roll, then heave). */
        public double[] toWorld(double x, double y, double z) {
            double[] v = rotZ(x, y, z, Math.toRadians(-roll));
            v = rotX(v[0], v[1], v[2], Math.toRadians(pitch));
            v = rotY(v[0], v[1], v[2], Math.toRadians(-yaw));
            v[1] += heave;
            return v;
        }

        /** World offset from the pivot → deck-local offset (the inverse of {@link #toWorld}). */
        public double[] toLocal(double x, double y, double z) {
            double[] v = rotY(x, y - heave, z, Math.toRadians(yaw));
            v = rotX(v[0], v[1], v[2], Math.toRadians(-pitch));
            return rotZ(v[0], v[1], v[2], Math.toRadians(roll));
        }

        /** Rotation as a quaternion {x, y, z, w} (same order as {@link #toWorld}). */
        public float[] quaternion() {
            double[] qy = axis(0, 1, 0, Math.toRadians(-yaw));
            double[] qx = axis(1, 0, 0, Math.toRadians(pitch));
            double[] qz = axis(0, 0, 1, Math.toRadians(-roll));
            double[] q = mul(mul(qy, qx), qz);
            return new float[] {(float) q[0], (float) q[1], (float) q[2], (float) q[3]};
        }
    }

    private static double[] rotX(double x, double y, double z, double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[] {x, y * c - z * s, y * s + z * c};
    }

    private static double[] rotY(double x, double y, double z, double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[] {x * c + z * s, y, -x * s + z * c};
    }

    private static double[] rotZ(double x, double y, double z, double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[] {x * c - y * s, x * s + y * c, z};
    }

    private static double[] axis(double x, double y, double z, double a) {
        double s = Math.sin(a / 2);
        return new double[] {x * s, y * s, z * s, Math.cos(a / 2)};
    }

    private static double[] mul(double[] a, double[] b) {
        return new double[] {
            a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
            a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
            a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
            a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
        };
    }

    /**
     * @param bob heave amplitude of the idle bob (blocks)
     * @param sway roll amplitude of the idle sway (degrees)
     * @param periodTicks idle bob period
     * @param tiltRate how fast a tilt eases in and out (degrees per tick)
     */
    public record Rules(double bob, double sway, int periodTicks, double tiltRate) {
        public static final Rules DEFAULT = new Rules(0.12, 1.5, 120, 0.6);
    }

    private final Rules r;
    private double roll;
    private double rollTarget;
    private long rollUntil = -1;
    private double yaw;
    private double yawSpeed;
    private long spinUntil = -1;
    private double jolt;

    public DeckMotion(Rules r) {
        this.r = r;
    }

    /** Leans the deck to {@code degrees} roll for {@code ticks}, then eases back. */
    public void tilt(double degrees, int ticks, long now) {
        rollTarget = degrees;
        rollUntil = now + ticks;
    }

    /** Eases an active tilt toward level by {@code share} (0–1) of its angle (the captain). */
    public void counterTilt(double share) {
        rollTarget *= 1 - Math.clamp(share, 0, 1);
    }

    /** Turns the deck by {@code degrees} over {@code ticks}. */
    public void spin(double degrees, int ticks, long now) {
        if (ticks <= 0) {
            yaw += degrees;
            return;
        }
        yawSpeed = degrees / ticks;
        spinUntil = now + ticks;
    }

    /** A shove that lifts the deck and settles (blocks). */
    public void jolt(double heave) {
        jolt = Math.max(jolt, heave);
    }

    /** Advances eased values by one tick. */
    public void tick(long now) {
        double target = now < rollUntil ? rollTarget : 0;
        if (Math.abs(target - roll) <= r.tiltRate()) {
            roll = target;
        } else {
            roll += Math.signum(target - roll) * r.tiltRate();
        }
        if (now <= spinUntil) {
            yaw += yawSpeed;
        }
        jolt *= 0.9;
        if (jolt < 1e-3) {
            jolt = 0;
        }
    }

    /** Pose on a tick: idle bob and sway on top of the eased tilt, spin and jolt. */
    public Pose at(long now) {
        double t = (double) now / Math.max(1, r.periodTicks());
        double heave = r.bob() * Math.sin(t * Math.PI * 2) + jolt;
        double sway = r.sway() * Math.sin(t * Math.PI * 2 * 0.77 + 1.3);
        return new Pose(heave, roll + sway, 0, yaw);
    }

    /** Limit visual displacement over the fixed raft floor to less than half a block. */
    public Pose raftPose(long now) {
        Pose raw = at(now);
        return new Pose(Math.clamp(raw.heave(), -.1, .1), Math.clamp(raw.roll(), -3.5, 3.5), 0, 0);
    }

    /** Current tilt without the idle sway (slides players toward the low side). */
    public double tiltRoll() {
        return roll;
    }

    public boolean tilting() {
        return Math.abs(roll) > 0.5;
    }

    public double yaw() {
        return yaw;
    }

    public boolean spinning(long now) {
        return now < spinUntil;
    }
}
