package wiki.creeper.harbor.quest.bridge;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.world.api.event.ShipSummonEvent;
import wiki.creeper.harbor.world.api.event.TreasureClaimedEvent;

/** Only linked on a gameplay server providing Harbor-World. */
public record VoyagePractice(QuestEngine engine) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void launch(ShipSummonEvent event) {
        engine.progress(
                event.getPlayer(), "practice", o -> o.target().raw().equals("ship"), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void treasure(TreasureClaimedEvent event) {
        engine.progress(
                event.getPlayer(), "practice", o -> o.target().raw().equals("treasure"), 1, false);
    }
}
