package wiki.creeper.harbor.world.housing;

import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.*;
import wiki.creeper.harbor.world.WorldKit;

final class ShoreProtection implements Listener {
    private final WorldKit kit;
    private final PlotStore store;
    final Reclamation reclamation;

    ShoreProtection(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
        reclamation = new Reclamation(kit, store);
    }

    static boolean reserved(WorldKit kit, Block b, boolean placing) {
        int cell = kit.balance().housingCell();
        int x = b.getX(), z = b.getZ();
        var p = new ShorePlan(IslandLayout.local(x, cell), IslandLayout.local(z, cell));
        return p.blocked(
                IslandLayout.height(p.x(), p.z(), x, z),
                b.getY() - kit.balance().housingFloorY(),
                placing);
    }

    boolean blocked(Block b) {
        return store.isHousingWorld(b.getWorld()) && reserved(kit, b, true);
    }

    private boolean deny(Player p, Block b, boolean placing) {
        if (!store.isHousingWorld(b.getWorld())
                || !reserved(kit, b, placing)
                || p.hasPermission("harbor.world.bypass")) return false;
        p.sendActionBar(net.kyori.adventure.text.Component.text("해변과 수로는 보호됩니다. 해안 확장은 /부두 간척 정보"));
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        if (deny(e.getPlayer(), e.getBlockPlaced(), true)
                || (e instanceof BlockMultiPlaceEvent multi
                        && multi.getReplacedBlockStates().stream()
                                .anyMatch(s -> deny(e.getPlayer(), s.getBlock(), true))))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void damage(BlockDamageEvent e) {
        if (deny(e.getPlayer(), e.getBlock(), false)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void remove(BlockBreakEvent e) {
        if (deny(e.getPlayer(), e.getBlock(), false)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent e) {
        if (deny(e.getPlayer(), e.getBlock(), false)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void empty(PlayerBucketEmptyEvent e) {
        if (deny(e.getPlayer(), e.getBlock(), true)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void absorb(SpongeAbsorbEvent e) {
        if (e.getBlocks().stream().anyMatch(s -> blocked(s.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void form(BlockFormEvent e) {
        if (blocked(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void change(EntityChangeBlockEvent e) {
        if (blocked(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void dispense(BlockDispenseEvent e) {
        var b = e.getBlock();
        if (store.isHousingWorld(b.getWorld())
                && b.getBlockData() instanceof Directional d
                && blocked(b.getRelative(d.getFacing()))) e.setCancelled(true);
    }

    @EventHandler
    public void furniture(wiki.creeper.harbor.core.api.event.FurniturePlaceEvent event) {
        var player = event.player();
        if (player != null && deny(player, event.location().getBlock(), true))
            event.setCancelled(true);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        reclamation.cancel(e.getPlayer());
    }

    @EventHandler
    public void leave(PlayerChangedWorldEvent e) {
        reclamation.cancel(e.getPlayer());
    }
}
