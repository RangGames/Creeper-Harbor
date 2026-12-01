package wiki.creeper.harbor.core.furniture;

import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

/**
 * Breaking a furniture barrier (creative) picks the furniture up instead of leaving the model
 * standing without its barrier. Clicks on the barrier are handled with placement in {@link
 * FurnitureManager}.
 */
final class FurnitureBarriers implements Listener {

    private final FurnitureManager furniture;

    FurnitureBarriers(FurnitureManager furniture) {
        this.furniture = furniture;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (furniture.checking() || event.getBlock().getType() != Material.BARRIER) {
            return;
        }
        furniture
                .boxOfBarrier(event.getBlock())
                .ifPresent(
                        box -> {
                            event.setCancelled(true);
                            furniture.remove(event.getPlayer(), box);
                        });
    }
}
