package wiki.creeper.harbor.world.islet;

import org.bukkit.block.Block;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.*;

/** Limit protection to the surface of a reserved footprint, including build/retirement windows. */
final class IslandProtection implements Listener {
    private final Archipelago sea;

    IslandProtection(Archipelago sea) {
        this.sea = sea;
    }

    private boolean inside(Block b) {
        return sea.protects(b.getLocation());
    }

    @EventHandler(ignoreCancelled = true)
    public void mine(BlockBreakEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        if (inside(e.getBlockPlaced())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void burn(BlockBurnEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void fire(BlockIgniteEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void decay(LeavesDecayEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void form(BlockFormEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void flow(BlockFromToEvent e) {
        if (inside(e.getToBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void vegetation(BlockFertilizeEvent e) {
        if (inside(e.getBlock()) || e.getBlocks().stream().anyMatch(b -> inside(b.getBlock())))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent e) {
        if (inside(e.getBlock())
                || e.getBlocks().stream()
                        .anyMatch(b -> inside(b) || inside(b.getRelative(e.getDirection()))))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent e) {
        if (inside(e.getBlock()) || e.getBlocks().stream().anyMatch(this::inside))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void pour(PlayerBucketEmptyEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void bucket(PlayerBucketFillEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void entity(EntityChangeBlockEvent e) {
        if (inside(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void blast(EntityExplodeEvent e) {
        e.blockList().removeIf(this::inside);
    }

    @EventHandler(ignoreCancelled = true)
    public void explosion(BlockExplodeEvent e) {
        e.blockList().removeIf(this::inside);
    }

    @EventHandler
    public void use(PlayerInteractEvent e) {
        var block = e.getClickedBlock();
        if (block != null && inside(block) && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            e.setUseInteractedBlock(Event.Result.DENY);
            var item = e.getItem();
            if (item != null && item.getType() != org.bukkit.Material.FISHING_ROD)
                e.setUseItemInHand(Event.Result.DENY);
        }
    }
}
