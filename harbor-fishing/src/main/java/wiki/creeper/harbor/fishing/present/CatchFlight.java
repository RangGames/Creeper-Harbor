package wiki.creeper.harbor.fishing.present;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * The caught fish's trip from the bobber to the angler's hand (proposed): the species rig leaves
 * the water at the bobber and flies along a quadratic Bezier arc, fast off the water and slowing
 * into the hand, head first along its path and wriggling (flop animation). The end point follows
 * the angler's hand every tick, so it lands in the hand even if they move. In the hand it lies on
 * its side and flops for {@link #HOLD_TICKS}, then is removed. Main thread only.
 */
final class CatchFlight {

    /** Ticks the fish flops in the hand after landing. */
    static final int HOLD_TICKS = 30;

    /** Flight time: ticks per block of distance, clamped (proposed values). */
    private static final double TICKS_PER_BLOCK = 0.9;

    private static final int MIN_TICKS = 8;
    private static final int MAX_TICKS = 18;

    /** Arc height above the higher end: base plus a share of the distance (blocks). */
    private static final double ARC_BASE = 1.2;

    private static final double ARC_PER_BLOCK = 0.18;

    /** Client interpolation of each step (teleport_duration), a little over one tick. */
    private static final int STEP_INTERPOLATION = 2;

    private static final double MAX_PITCH = 75;

    private final Tasks tasks;
    private final RigInstance rig;
    private final Player player;
    private final Location from;
    private final Vector control;
    private final int ticks;
    private int tick;
    private @Nullable BukkitTask task;

    private CatchFlight(Tasks tasks, RigInstance rig, Player player, Location from) {
        this.tasks = tasks;
        this.rig = rig;
        this.player = player;
        this.from = from;
        Location hand = hand(player);
        double distance = from.distance(hand);
        this.ticks = Math.clamp(Math.round(distance * TICKS_PER_BLOCK), MIN_TICKS, MAX_TICKS);
        Vector mid = from.toVector().midpoint(hand.toVector());
        double top = Math.max(from.getY(), hand.getY());
        mid.setY(top + ARC_BASE + distance * ARC_PER_BLOCK);
        this.control = mid;
    }

    /**
     * Starts the flight of a rig already spawned at {@code from} (the bobber). The rig is removed
     * when the flight and the hold are over, or as soon as the angler leaves.
     */
    static void start(Tasks tasks, RigInstance rig, Player player, Location from) {
        CatchFlight flight = new CatchFlight(tasks, rig, player, from);
        flight.task = tasks.timer(1, 1, flight::step);
    }

    /** Where the fish is held: in front of the eyes at hand height. */
    static Location hand(Player player) {
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) {
            dir = new Vector(0, 0, 1);
        }
        dir.normalize();
        Location at = eye.clone().add(dir.multiply(0.6)).add(0, -0.45, 0);
        // Lay the body on its side for display
        at.setYaw(eye.getYaw() + 90f);
        at.setPitch(0);
        return at;
    }

    private void step() {
        if (!rig.isValid() || !player.isOnline() || !player.getWorld().equals(from.getWorld())) {
            stop();
            rig.remove();
            return;
        }
        tick++;
        Location hand = hand(player);
        if (tick >= ticks) {
            rig.moveTo(hand, STEP_INTERPOLATION);
            rig.setHeading(hand.getYaw(), 0);
            stop();
            var _ = tasks.later(HOLD_TICKS, rig::remove);
            return;
        }
        // Ease out: leaves the water fast, slows into the hand
        double t = (double) tick / ticks;
        double s = 1 - (1 - t) * (1 - t);
        Vector a = from.toVector();
        Vector b = hand.toVector();
        double u = 1 - s;
        Vector point =
                a.clone()
                        .multiply(u * u)
                        .add(control.clone().multiply(2 * u * s))
                        .add(b.clone().multiply(s * s));
        // Tangent of the arc: the fish points along its path
        Vector tangent =
                control.clone()
                        .subtract(a)
                        .multiply(2 * u)
                        .add(b.clone().subtract(control).multiply(2 * s));
        Location at = point.toLocation(from.getWorld());
        rig.moveTo(at, STEP_INTERPOLATION);
        for (Player viewer : rig.root().getTrackedBy())
            viewer.spawnParticle(Particle.END_ROD, at, 1, .04, .04, .04, .002);
        double horizontal = Math.hypot(tangent.getX(), tangent.getZ());
        if (horizontal > 1e-6 || Math.abs(tangent.getY()) > 1e-6) {
            float yaw = (float) Math.toDegrees(Math.atan2(-tangent.getX(), tangent.getZ()));
            float pitch =
                    (float)
                            Math.clamp(
                                    -Math.toDegrees(Math.atan2(tangent.getY(), horizontal)),
                                    -MAX_PITCH,
                                    MAX_PITCH);
            rig.setHeading(yaw, pitch);
        }
    }

    private void stop() {
        BukkitTask t = task;
        if (t != null) {
            t.cancel();
            task = null;
        }
    }
}
