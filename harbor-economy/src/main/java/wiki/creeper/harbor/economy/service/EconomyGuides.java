package wiki.creeper.harbor.economy.service;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.economy.api.event.AuctionListedEvent;
import wiki.creeper.harbor.economy.api.event.FishSoldEvent;

/** The deposit box uses its own holder. A direct command can also bypass the browsing screens. */
public record EconomyGuides(HarborApi api) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void box(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player
                && event.getInventory().getHolder(false) instanceof SellMenu.Box)
            api.guide(player, GuideTopic.SELL);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void listed(AuctionListedEvent event) {
        var player = Bukkit.getPlayer(event.seller());
        if (player != null) api.guide(player, GuideTopic.AUCTION);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void sold(FishSoldEvent event) {
        var player = Bukkit.getPlayer(event.player());
        if (player != null) api.guide(player, GuideTopic.SELL);
    }
}
