package wiki.creeper.harbor.fishing.session;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import wiki.creeper.harbor.core.api.HarborApi;

/** Lobby only. Block both hands and all rods without consuming unrelated right clicks. */
public record LobbyFishing(HarborApi api) implements Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        event.setCancelled(true);
        if (event.getState() == PlayerFishEvent.State.FISHING) {
            api.ui().actionBar(event.getPlayer(), api.messages().get("fishing.no_region"));
        } else {
            // A hook already in the water must not yield vanilla loot or experience.
            event.setExpToDrop(0);
            event.getHook().remove();
        }
    }
}
