package wiki.creeper.harbor.core.furniture;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Interaction;
import wiki.creeper.harbor.common.content.type.FurnitureDef;

/** Beds occupy the middle row and one row at either end. */
final class BedLayout {
    private BedLayout() {}

    // Old beds used a 1.44-high interaction and two barriers in the middle row only.
    static boolean legacy(Interaction box, FurnitureDef def) {
        return def.lie() != null
                && def.solid()
                && box.getInteractionHeight() > 1f
                && def.solidCells() == 1;
    }

    static boolean supported(Block cell) {
        Block below = cell.getRelative(BlockFace.DOWN);
        return below.getType() != Material.BARRIER
                && below.getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.CENTER);
    }

    /** Allow a click on a wall above the floor, without crossing solid blocks. */
    static Block settle(Block target) {
        Block cell = target;
        for (int i = 0; i < 2 && cell.isReplaceable(); i++) {
            Block below = cell.getRelative(BlockFace.DOWN);
            if (!below.isReplaceable() || below.isLiquid()) break;
            cell = below;
        }
        return cell;
    }

    static List<Block> columns(Location center, int span, boolean legacy) {
        return positions(center, span, legacy).stream().map(Location::getBlock).toList();
    }

    static List<Location> positions(Location center, int span, boolean legacy) {
        if (!legacy && center.getYaw() % 90 != 0) {
            return FurniturePlacement.diagonal(center, span, 3);
        }
        double yaw = Math.toRadians(center.getYaw());
        long x = Math.round(Math.cos(yaw));
        long z = Math.round(Math.sin(yaw));
        int radius = legacy ? 0 : 1;
        List<Location> result = new ArrayList<>();
        for (int i = 0; i < span; i++) {
            double side = i - (span - 1) / 2.0;
            for (int row = -radius; row <= radius; row++) {
                result.add(center.clone().add(x * side - z * row, 0, z * side + x * row));
            }
        }
        return result;
    }
}
