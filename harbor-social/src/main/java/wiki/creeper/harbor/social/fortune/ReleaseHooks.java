package wiki.creeper.harbor.social.fortune;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.collection.api.event.FishReleasedEvent;

/**
 * Bridge (registered only when Harbor-Collection is enabled): releases for the bad-luck mission.
 */
final class ReleaseHooks implements Listener {

    private final FortuneService fortunes;

    ReleaseHooks(FortuneService fortunes) {
        this.fortunes = fortunes;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void collected(wiki.creeper.harbor.collection.api.event.CollectionRegisteredEvent e) {
        wiki.creeper.harbor.social.gather.Activity.record(
                fortunes.social().api(), e.player(), 0, 0, 0, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRelease(FishReleasedEvent event) {
        Player p = Bukkit.getPlayer(event.player());
        if (p != null) {
            fortunes.mission(p, "release", 1);
        }
    }
}
