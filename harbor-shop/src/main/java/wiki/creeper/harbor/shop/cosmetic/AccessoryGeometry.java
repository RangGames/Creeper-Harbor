package wiki.creeper.harbor.shop.cosmetic;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import wiki.creeper.harbor.shop.content.ShopSettings;

/** Where back decorations and balloons sit on a player (AccessoryManager's math). */
final class AccessoryGeometry {

    private AccessoryGeometry() {}

    /*
     * Player model geometry (vanilla, blocks): neck height standing, crouching and lying (swimming
     * or gliding, measured along the body from the hitbox center), and the crouch forward tilt.
     */
    private static final double NECK_STANDING = 1.40;
    private static final double NECK_CROUCHING = 1.20;
    private static final double NECK_LYING = 0.45;
    private static final double LYING_FORWARD = 0.40;
    private static final double CROUCH_TILT = Math.toDegrees(0.5);

    /*
     * Swimming (vanilla player renderer): the model is moved 1 block down and 0.3 back, then
     * pitched forward around the feet by 90 degrees plus the look pitch (in water).
     */
    private static final double SWIM_NECK_UP = NECK_STANDING - 1.0;
    private static final double SWIM_NECK_BACK = 0.30;

    /** Balloon lean: radians per block of drift in one tick, and the most it leans. */
    private static final double BALLOON_LEAN_PER_BLOCK = 4.0;

    private static final double MAX_BALLOON_LEAN = 0.5;

    /**
     * The backpack's transformation, measured from where clients seat a passenger on the player
     * (the top of their hitbox for the current pose), in world axes since the display's own
     * rotation stays 0.
     */
    static Transformation backpackShape(
            Player player, float body, Pose pose, ShopSettings.Accessory cfg) {
        Location at = backpackAt(player, body, pose, cfg);
        Location seat = where(player).add(0, player.getHeight(), 0);
        Quaternionf turn =
                new Quaternionf()
                        .rotationYXZ(
                                (float) Math.toRadians(-at.getYaw()),
                                (float) Math.toRadians(at.getPitch()),
                                0f);
        return new Transformation(
                new Vector3f(
                        (float) (at.getX() - seat.getX()),
                        (float) (at.getY() - seat.getY()),
                        (float) (at.getZ() - seat.getZ())),
                turn,
                new Vector3f(1, 1, 1),
                new Quaternionf());
    }

    /**
     * Where the backpack sits: hung from the neck and tilted with the body the way the player model
     * is drawn (upright, crouching forward, or lying while swimming and gliding; a swimmer's body pitches
     * with their look).
     */
    static Location backpackAt(Player player, float body, Pose pose, ShopSettings.Accessory cfg) {
        float yaw = body;
        Vector forward = forward(yaw);
        double neck = NECK_STANDING;
        double neckForward = 0;
        double tilt = 0;
        switch (pose) {
            case SNEAKING -> {
                neck = NECK_CROUCHING;
                tilt = CROUCH_TILT;
            }
            case SWIMMING -> {
                // The body follows the look pitch in water; crawling on land stays level
                tilt = 90 + (player.isInWater() ? where(player).getPitch() : 0);
                double r = Math.toRadians(tilt);
                neck = SWIM_NECK_UP * Math.cos(r) + SWIM_NECK_BACK * Math.sin(r);
                neckForward = SWIM_NECK_UP * Math.sin(r) - SWIM_NECK_BACK * Math.cos(r);
            }
            case FALL_FLYING, SPIN_ATTACK -> {
                neck = NECK_LYING;
                neckForward = LYING_FORWARD;
                tilt = 90;
            }
            default -> {}
        }
        double below = NECK_STANDING - cfg.backpackHeight();
        double behind = cfg.backpackBack();
        double t = Math.toRadians(tilt);
        double alongForward = neckForward - below * Math.sin(t) - behind * Math.cos(t);
        double up = neck - below * Math.cos(t) + behind * Math.sin(t);
        Location at = where(player).add(forward.multiply(alongForward)).add(0, up, 0);
        at.setYaw(yaw + cfg.backpackYaw());
        at.setPitch((float) tilt);
        return at;
    }

    /** Balloon rotation: facing the body yaw, leaning back against its drift (world axes). */
    static Transformation balloonPose(float yaw, Vector drift) {
        Quaternionf lean = new Quaternionf();
        double speed = Math.hypot(drift.getX(), drift.getZ());
        if (speed > 1.0e-4) {
            float angle = (float) -Math.min(MAX_BALLOON_LEAN, speed * BALLOON_LEAN_PER_BLOCK);
            Vector3f axis =
                    new Vector3f((float) drift.getZ(), 0, (float) -drift.getX()).normalize();
            lean.rotateAxis(angle, axis);
        }
        Quaternionf face = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
        return new Transformation(new Vector3f(), lean, new Vector3f(1, 1, 1), face);
    }

    /** Degrees wrapped to [-180, 180). */
    static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) {
            d -= 360f;
        }
        if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    /** Horizontal facing of a yaw (Minecraft: yaw 0 faces +Z). */
    static Vector forward(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vector(-Math.sin(rad), 0, Math.cos(rad));
    }

    /** The player's location (never null for an online player). */
    static Location where(Player player) {
        return java.util.Objects.requireNonNull(player.getLocation());
    }
}
