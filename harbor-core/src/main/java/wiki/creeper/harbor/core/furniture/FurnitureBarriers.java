package wiki.creeper.harbor.core.furniture;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

/**
 * Breaking a furniture barrier (creative) picks the furniture up instead of leaving the model
 * standing without its barrier. Clicks on the barrier are handled with placement in {@link
 * FurnitureManager}. A piece's top block (proposed, such as a lamp post's lantern) is a real block:
 * breaking it picks the piece up the same way, and explosions and pistons leave it alone, so it is
 * never dropped as an item.
 */
final class FurnitureBarriers implements Listener {

    private final FurnitureManager furniture;

    FurnitureBarriers(FurnitureManager furniture) {
        this.furniture = furniture;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (furniture.checking()) {
            return;
        }
        Block block = event.getBlock();
        (block.getType() == Material.BARRIER
                        ? furniture.boxOfBarrier(block)
                        : furniture.boxOfTop(block))
                .ifPresent(
                        box -> {
                            event.setCancelled(true);
                            furniture.remove(event.getPlayer(), box);
                        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        spare(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        spare(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isTop)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isTop)) {
            event.setCancelled(true);
        }
    }

    private void spare(List<Block> blocks) {
        blocks.removeIf(this::isTop);
    }

    private boolean isTop(Block block) {
        return block.getType() != Material.BARRIER
                && block.getType() != Material.AIR
                && furniture.boxOfTop(block).isPresent();
    }
}
