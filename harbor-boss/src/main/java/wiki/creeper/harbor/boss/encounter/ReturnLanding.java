package wiki.creeper.harbor.boss.encounter;

import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/** Resolves a safe landing on the main thread, in loaded chunks only. */
public final class ReturnLanding {
    private ReturnLanding() {}

    /** Prefer the exact boarding spot, then nearby ground or the sea surface above a dive. */
    public static Optional<Location> near(Location origin) {
        World world = origin.getWorld();
        if (world == null
                || !world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) {
            return Optional.empty();
        }
        if (safe(origin)) return Optional.of(origin);
        Location center = origin.toBlockLocation().add(.5, 0, .5);
        center.setYaw(origin.getYaw());
        center.setPitch(origin.getPitch());
        for (int radius = 0; radius <= 3; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy : HEIGHTS) {
                        Location candidate = center.clone().add(dx, dy, dz);
                        if (safe(candidate)) return Optional.of(candidate);
                    }
                }
            }
        }
        if (origin.getBlock().getType() == Material.WATER) {
            for (int i = 0; i < 64 && center.getY() < world.getMaxHeight() - 2; i++) {
                if (center.getBlock().getType() != Material.WATER) break;
                center.add(0, 1, 0);
                if (safe(center)) return Optional.of(center);
            }
        }
        return Optional.empty();
    }

    private static final int[] HEIGHTS = {0, 1, -1, 2, -2, 3, -3};

    private static boolean safe(Location at) {
        World world = at.getWorld();
        if (world == null
                || at.getY() < world.getMinHeight() + 1
                || at.getY() + 1.8 >= world.getMaxHeight()
                || !world.getWorldBorder().isInside(at)) return false;
        int minX = Location.locToBlock(at.getX() - .299),
                maxX = Location.locToBlock(at.getX() + .299);
        int minZ = Location.locToBlock(at.getZ() - .299),
                maxZ = Location.locToBlock(at.getZ() + .299);
        int feet = at.getBlockY(), head = Location.locToBlock(at.getY() + 1.799);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) return false;
                for (int y = feet; y <= head; y++) {
                    Block b = world.getBlockAt(x, y, z);
                    if (!clear(b)) return false;
                }
            }
        }
        Block floor = at.getBlock().getRelative(0, -1, 0);
        if (floor.getType() == Material.WATER) return true;
        if (!floor.getType().isSolid() || floor.isPassable() || hazard(floor.getType()))
            return false;
        var box = floor.getBoundingBox();
        return box.getMaxY() <= at.getY() + .01
                && box.getMaxY() >= at.getY() - 1
                && box.getMinX() <= at.getX()
                && box.getMaxX() >= at.getX()
                && box.getMinZ() <= at.getZ()
                && box.getMaxZ() >= at.getZ();
    }

    private static boolean clear(Block b) {
        return b.isPassable() && !b.isLiquid() && !hazard(b.getType());
    }

    private static boolean hazard(Material m) {
        return switch (m) {
            case LAVA,
                    BUBBLE_COLUMN,
                    MAGMA_BLOCK,
                    FIRE,
                    SOUL_FIRE,
                    CAMPFIRE,
                    SOUL_CAMPFIRE,
                    POWDER_SNOW,
                    CACTUS,
                    SWEET_BERRY_BUSH,
                    WITHER_ROSE,
                    POINTED_DRIPSTONE,
                    NETHER_PORTAL,
                    END_PORTAL,
                    END_GATEWAY ->
                    true;
            default -> false;
        };
    }
}
