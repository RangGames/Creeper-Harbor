package wiki.creeper.harbor.fishing.food;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;

/** The lobby shares inventories but does not run food effects or gameplay objectives. */
public record LobbyMeals(HarborApi api) implements Listener {
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void consume(PlayerItemConsumeEvent event) {
        if (api.items().read(event.getItem()).orElse(null) instanceof HarborItem.Plain item
                && item.id().id().hasPrefix("item/food/")) {
            event.setCancelled(true);
            api.messages().send(event.getPlayer(), "gather.lobby_meal");
        }
    }
}
