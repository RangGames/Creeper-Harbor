package wiki.creeper.harbor.social.gather;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.economy.api.event.ItemCraftedEvent;

public record CookingActivity(HarborApi api) implements Listener {
    @EventHandler
    public void cooked(ItemCraftedEvent e) {
        if (e.result().id().path().startsWith("item/food/"))
            Activity.record(api, e.player(), 0, e.amount(), 0, 0);
    }
}
