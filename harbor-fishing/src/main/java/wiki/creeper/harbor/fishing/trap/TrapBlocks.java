package wiki.creeper.harbor.fishing.trap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;

/**
 * World side of a trap: buoy spot lookup, the owner-only look ({@link TrapViews}) and cleanup of
 * barrel blocks left from before owner-only looks. Main thread only.
 */
final class TrapBlocks {

    private final TrapViews views;

    TrapBlocks(TrapViews views) {
        this.views = views;
    }

    static RegionDef.@Nullable Point nearestBuoy(RegionDef region, Location at, double radius) {
        return nearest(region.trapZone(), at.getX(), at.getZ(), radius, p -> true);
    }

    static RegionDef.@Nullable Point nearest(
            java.util.List<RegionDef.Point> points,
            double x,
            double z,
            double radius,
            java.util.function.Predicate<RegionDef.Point> eligible) {
        RegionDef.Point best = null;
        double bestDist = radius * radius;
        for (RegionDef.Point p : points) {
            double dx = p.x() - x;
            double dz = p.z() - z;
            double d = dx * dx + dz * dz;
            if (d <= bestDist && eligible.test(p)) {
                best = p;
                bestDist = d;
            }
        }
        return best;
    }

    /** Shows the new trap to its owner (nothing is placed in the world). */
    void build(Block spot, long id, ItemDef def, Player owner) {
        views.add(
                id,
                owner.getUniqueId(),
                spot.getWorld().getName(),
                spot.getX(),
                spot.getY(),
                spot.getZ(),
                def.id());
    }

    /**
     * Removes the look, and a barrel block from before owner-only looks if its chunk is loaded
     * (otherwise that one is cleaned up when the chunk loads).
     */
    void demolish(String worldName, int x, int y, int z, long id) {
        views.remove(id);
        World world = Bukkit.getWorld(worldName);
        if (world == null || !world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() != Material.BARREL) {
            return;
        }
        BlockState state = block.getState(false);
        if (state instanceof TileState tile) {
            Long at =
                    tile.getPersistentDataContainer().get(views.trapKey(), PersistentDataType.LONG);
            if (at != null && at == id) {
                block.setType(Material.AIR);
            }
        }
    }
}
