package wiki.creeper.harbor.collection.hook;

import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import wiki.creeper.harbor.collection.api.AquariumService;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.service.Locs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.world.api.AquariumSouvenirs;

/** The existing canopy, counter, posts and barrel form one shop. */
record SouvenirCounter(HarborApi api, AquariumService aquarium, AquariumSouvenirs shop)
        implements Listener {

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || wiki.creeper.harbor.core.api.DialogClicks.consumed(event)) return;
        Block block = event.getClickedBlock();
        if (block == null || !counter(block)) return;
        // Suppress vanilla storage and held-item use on both hands. Only open one screen.
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!canUse(player, block)) return;
        shop.open(player, () -> canUse(player, block) && counter(block));
    }

    private boolean counter(Block block) {
        var d = api.content().snapshot().single(AquariumRules.TYPE).display();
        if (!d.enabled()
                || !d.world().equals(block.getWorld().getName())
                || !d.souvenirCounter().contains(block.getX(), block.getY(), block.getZ())
                || aquarium.status().stage() < d.souvenirStage()) return false;
        return switch (block.getType()) {
            case BARREL, SPRUCE_SLAB, SPRUCE_FENCE, LANTERN, WHITE_WOOL, CYAN_WOOL -> true;
            default -> false;
        };
    }

    private boolean canUse(Player player, Block block) {
        return player.isOnline()
                && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && player.hasPermission("harbor.world.housing")
                && !api.players().frozen(player.getUniqueId())
                && api.players().get(player.getUniqueId()).isPresent()
                && player.getWorld().equals(block.getWorld())
                && Locs.of(player).distanceSquared(block.getLocation().add(0.5, 0.5, 0.5)) <= 64;
    }
}
