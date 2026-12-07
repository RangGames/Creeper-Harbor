package wiki.creeper.harbor.jobs.service;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/**
 * Bow spray of the ocean explorer's rowboat on the job selection screen: the SPLASH droplets a
 * sailing ship throws off its bow (ShipFx in the World module), shown to the viewer only. The boat
 * stands still, so the droplets run back along the hull from the bow, as the water does past a boat
 * under way.
 */
final class JobScreenSpray {

    /** The pose turns the character and its boat this far to its right (job_pose "explore"). */
    private static final double BOAT_TURN = 40;

    /** Rowboat hull length and beam in blocks (ships.yml ship/rowboat). */
    private static final double LENGTH = 2.1875;

    private static final double BEAM = 1.5625;

    /** Droplets per side per tick. */
    private static final int COUNT = 3;

    /** How fast the droplets run back along the hull, and out from it (blocks per tick). */
    private static final double BACK = 0.25;

    private static final double OUT = 0.1;

    private JobScreenSpray() {}

    /** One tick of spray at the boat standing at {@code stand} (feet, yaw = character facing). */
    static void tick(Player viewer, Location stand) {
        double yaw = Math.toRadians(stand.getYaw() + BOAT_TURN);
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double sx = -fz;
        double sz = fx;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < COUNT; i++) {
                // Beside the bow, at the waterline
                double along = LENGTH * (0.3 + 0.2 * rnd.nextDouble());
                double off = BEAM * 0.5 + 0.05;
                Location at =
                        new Location(
                                stand.getWorld(),
                                stand.getX() + fx * along + sx * side * off,
                                stand.getY() + 0.08,
                                stand.getZ() + fz * along + sz * side * off);
                double spread = OUT * (0.75 + 0.5 * rnd.nextDouble());
                double back = BACK * (0.75 + 0.5 * rnd.nextDouble());
                // count 0: the offsets are the droplet's velocity
                viewer.spawnParticle(
                        Particle.SPLASH,
                        at,
                        0,
                        sx * side * spread - fx * back,
                        0.0,
                        sz * side * spread - fz * back,
                        1.0);
            }
        }
    }
}
