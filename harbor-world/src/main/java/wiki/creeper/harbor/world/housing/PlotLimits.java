package wiki.creeper.harbor.world.housing;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Shared cell exclusions and per-plot building limits. */
final class PlotLimits {
    private PlotLimits() {}

    private static final NamespacedKey FURNITURE = new NamespacedKey("harbor", "furniture");
    static final Set<Material> REDSTONE =
            EnumSet.of(
                    Material.REDSTONE_WIRE,
                    Material.REPEATER,
                    Material.COMPARATOR,
                    Material.PISTON,
                    Material.STICKY_PISTON,
                    Material.OBSERVER,
                    Material.DISPENSER,
                    Material.DROPPER,
                    Material.HOPPER,
                    Material.REDSTONE_TORCH,
                    Material.REDSTONE_WALL_TORCH,
                    Material.REDSTONE_LAMP,
                    Material.DAYLIGHT_DETECTOR,
                    Material.TARGET,
                    Material.LEVER,
                    Material.TRIPWIRE_HOOK,
                    Material.SCULK_SENSOR);

    static boolean entry(PlotState state, Location at) {
        PlotInfo plot = state.info;
        if (entryCell(at, plot.spawnX(), plot.spawnY(), plot.spawnZ())) return true;
        for (Location loc : state.pendingEntries) {
            if (entryCell(at, loc.getX(), loc.getY(), loc.getZ())) return true;
        }
        return false;
    }

    static boolean entryCell(Location at, double x, double y, double z) {
        return at.getBlockX() == (int) Math.floor(x)
                && at.getBlockZ() == (int) Math.floor(z)
                && Math.abs(at.getBlockY() - Math.floor(y)) <= 1;
    }

    static boolean outside(PlotState state, Block block) {
        return !state.info.contains(state.info.world(), block.getX() + 0.5, block.getZ() + 0.5)
                || entry(state, block.getLocation());
    }

    /**
     * Number of entities in the plot (excluding players, non-persistent entities and plugin decor).
     */
    static boolean overEntityLimit(WorldKit kit, PlotStore store, Location at) {
        Optional<PlotState> s = store.stateAt(at);
        World world = at.getWorld();
        if (s.isEmpty() || world == null) {
            return true;
        }
        PlotInfo p = s.get().info;
        BoundingBox box =
                new BoundingBox(
                        p.minX(),
                        world.getMinHeight(),
                        p.minZ(),
                        p.maxX() + 1,
                        world.getMaxHeight(),
                        p.maxZ() + 1);
        int count = 0;
        for (Entity e : world.getNearbyEntities(box)) {
            if (e instanceof Player
                    || !e.isPersistent()
                    || e.getPersistentDataContainer().has(kit.key("decor"))
                    || ((e instanceof ItemDisplay || e instanceof Interaction)
                            && e.getPersistentDataContainer()
                                    .has(FURNITURE, PersistentDataType.STRING))) {
                continue;
            }
            count++;
        }
        return count >= kit.balance().housingEntityLimit();
    }
}
