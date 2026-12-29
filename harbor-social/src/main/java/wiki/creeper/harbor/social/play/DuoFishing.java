package wiki.creeper.harbor.social.play;

import org.bukkit.event.*;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;

record DuoFishing(Companions hub) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void caught(FishCaughtEvent event) {
        if (event.source() == CatchSource.ROD && !event.released() && !event.capped())
            hub.caught(event.getPlayer(), event.fish().name());
    }
}
