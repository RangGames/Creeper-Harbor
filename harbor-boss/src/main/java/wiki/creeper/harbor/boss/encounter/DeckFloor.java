package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Shulker;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.logic.DeckMotion;

/** Physical floor for the rotating ships. The raft uses its own fixed barrier floor. */
final class DeckFloor {

    // Adjacent carriers are two blocks apart. At 45 degrees their axis-aligned colliders
    // must span 2*sqrt(2) minus the player's 0.6 block width, with some movement tolerance.
    static final double WIDTH = 2.4;
    private static final double TOLERANCE = 0.12;

    private record Tile(ItemDisplay carrier, Shulker shell, double x, double z) {
        boolean align(Location top) {
            if (!carrier.isValid() || !shell.isValid()) return false;
            if (!carrier.equals(shell.getVehicle()) && !carrier.addPassenger(shell)) return false;
            // Use the actual vehicle attachment height, including the scaled shell.
            double dy = shell.getBoundingBox().getMaxY() - carrier.getY();
            Location destination = top.clone().subtract(0, dy, 0);
            if (!carrier.teleport(destination) || !carrier.equals(shell.getVehicle())) return false;
            var box = shell.getBoundingBox();
            // Mounting can first snap a shulker to a full block. Calibrate once more after
            // its vehicle has actually positioned the passenger.
            double correction = top.getY() - box.getMaxY();
            if (Math.abs(correction) >= TOLERANCE) {
                if (!carrier.teleport(destination.add(0, correction, 0))
                        || !carrier.equals(shell.getVehicle())) return false;
                box = shell.getBoundingBox();
            }
            // A newly spawned shell initially has its unscaled dimensions on some servers.
            return Math.abs(box.getWidthX() - WIDTH) < 0.01
                    && Math.abs(box.getWidthZ() - WIDTH) < 0.01
                    && Math.abs(box.getMaxY() - top.getY()) < TOLERANCE
                    && Math.abs(box.getCenterX() - top.getX()) < TOLERANCE
                    && Math.abs(box.getCenterZ() - top.getZ()) < TOLERANCE;
        }
    }

    private final List<Tile> tiles = new ArrayList<>();

    boolean add(Location pivot, double x, double z, int update) {
        Location top = pivot.clone().add(x, 0, z);
        Location bottom = top.clone().subtract(0, WIDTH, 0);
        ItemDisplay carrier =
                pivot.getWorld()
                        .spawn(
                                bottom,
                                ItemDisplay.class,
                                d -> {
                                    d.setPersistent(false);
                                    d.setTeleportDuration(update);
                                });
        @Nullable Shulker shell = null;
        boolean accepted = false;
        try {
            shell =
                    pivot.getWorld()
                            .spawn(
                                    bottom,
                                    Shulker.class,
                                    s -> {
                                        s.setPersistent(false);
                                        s.setAI(false);
                                        s.setInvisible(true);
                                        s.setSilent(true);
                                        s.setInvulnerable(true);
                                        s.setGravity(false);
                                        s.setCollidable(true);
                                        s.setPeek(0);
                                        AttributeInstance scale = s.getAttribute(Attribute.SCALE);
                                        if (scale != null) scale.setBaseValue(WIDTH);
                                    });
            Tile tile = new Tile(carrier, shell, x, z);
            if (!tile.align(top)) return false;
            tiles.add(tile);
            accepted = true;
            return true;
        } finally {
            if (!accepted) {
                if (shell != null) shell.remove();
                carrier.remove();
            }
        }
    }

    boolean move(DeckMotion.Pose pose, Location pivot) {
        for (Tile tile : tiles) {
            double[] pos = pose.toWorld(tile.x(), 0, tile.z());
            if (!tile.align(pivot.clone().add(pos[0], pos[1], pos[2]))) return false;
        }
        return !tiles.isEmpty();
    }

    int size() {
        return tiles.size();
    }

    void clear() {
        for (Tile tile : tiles) {
            tile.shell().remove();
            tile.carrier().remove();
        }
        tiles.clear();
    }
}
