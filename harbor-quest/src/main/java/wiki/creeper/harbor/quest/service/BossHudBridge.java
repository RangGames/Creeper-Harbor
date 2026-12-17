package wiki.creeper.harbor.quest.service;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.boss.api.BossService;
import wiki.creeper.harbor.boss.api.event.BossEncounterStartEvent;

/**
 * Optional Boss link. The encounter service owns membership, including late joins and reconnects.
 */
public final class BossHudBridge implements Listener {
    private final Tracker tracker;
    private final FirstVoyage voyage;

    public BossHudBridge(QuestEngine engine, FirstVoyage voyage) {
        this.tracker = engine.tracker();
        this.voyage = voyage;
        var bosses = Bukkit.getServicesManager().load(BossService.class);
        if (bosses != null) tracker.guides.encounterCheck(bosses::inEncounter);
        else
            tracker.guides.encounterCheck(
                    id -> {
                        var player = Bukkit.getPlayer(id);
                        return player != null
                                && engine.deps
                                        .npcs()
                                        .busyReason(player)
                                        .filter("encounter"::equals)
                                        .isPresent();
                    });
    }

    // The event precedes registration and the first boss HUD frame. Do not wait for the next poll.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStart(BossEncounterStartEvent event) {
        for (var id : event.encounter().members()) {
            var player = Bukkit.getPlayer(id);
            if (player == null) continue;
            voyage.suspend(player);
            tracker.trackerBar.forget(id);
            tracker.locator.hide(player);
        }
    }
}
