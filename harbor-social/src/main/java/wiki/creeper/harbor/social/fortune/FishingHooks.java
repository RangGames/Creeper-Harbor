package wiki.creeper.harbor.social.fortune;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;

/** Bridge (registered only when Harbor-Fishing is enabled): catches of the lucky fish. */
final class FishingHooks implements Listener {

    private final FortuneService fortunes;

    FishingHooks(FortuneService fortunes) {
        this.fortunes = fortunes;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCatch(FishCaughtEvent event) {
        wiki.creeper.harbor.social.gather.Activity.record(
                fortunes.social().api(), event.getPlayer().getUniqueId(), 1, 0, 0, 0);
        if (!event.released()) {
            fortunes.caught(event.getPlayer(), event.fish().id().toString());
        }
    }
}
