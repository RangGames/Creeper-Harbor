package wiki.creeper.harbor.core.rig;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import wiki.creeper.harbor.common.rig.Quat;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.common.rig.Xform;

/**
 * Whole-rig frame applied on top of every part pose (split out of {@link CoreRig}): a fixed offset
 * ({@code RigInstance.setOffset}) and, once {@code RigInstance.turnTo} is used, the heading as a
 * rotation inside the transforms. Main thread only.
 */
final class RigFrame {

    private static final Quaternionf NO_ROTATION = new Quaternionf();
    private static final Quaternionf ITEM_FLIP =
            new Quaternionf(
                    (float) Quat.ITEM_FLIP.x(),
                    (float) Quat.ITEM_FLIP.y(),
                    (float) Quat.ITEM_FLIP.z(),
                    (float) Quat.ITEM_FLIP.w());

    private Vec3 offset = Vec3.ZERO;
    private boolean turning;
    private Quat turn = Quat.IDENTITY;
    private int turnTicks = 2;

    boolean turning() {
        return turning;
    }

    int turnTicks() {
        return turnTicks;
    }

    /** Sets the offset; false when it did not change. */
    boolean offset(Vec3 next) {
        if (next.sub(offset).length() < 1.0e-4) {
            return false;
        }
        offset = next;
        return true;
    }

    /** Heading rotation relative to the frozen entity rotation, interpolated over ticks. */
    void turn(Quat rotation, int ticks) {
        turning = true;
        turn = rotation.normalize();
        turnTicks = Math.clamp(ticks, 1, 10);
    }

    /** Part pose with the offset and heading applied. */
    Xform apply(Xform pose) {
        Xform shifted = new Xform(pose.translation().add(offset), pose.rotation(), pose.scale());
        return turning ? new Xform(Vec3.ZERO, turn, Vec3.ONE).then(shifted) : shifted;
    }

    /**
     * Rig-origin transform → Display transform. Pre-multiplies the instance scale, and item parts
     * correct the flip with the right rotation.
     */
    static Transformation toBukkit(Xform pose, double scale, boolean flip) {
        Xform x = scale == 1.0 ? pose : Xform.uniform(scale).then(pose);
        Vec3 t = x.translation();
        Quat q = x.rotation();
        Vec3 s = x.scale();
        return new Transformation(
                new Vector3f((float) t.x(), (float) t.y(), (float) t.z()),
                new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w()),
                new Vector3f((float) s.x(), (float) s.y(), (float) s.z()),
                flip ? new Quaternionf(ITEM_FLIP) : new Quaternionf(NO_ROTATION));
    }
}
