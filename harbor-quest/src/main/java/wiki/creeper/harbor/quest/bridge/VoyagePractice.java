package wiki.creeper.harbor.quest.bridge;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.world.api.event.ShipSummonEvent;
import wiki.creeper.harbor.world.api.event.TreasureClaimedEvent;

/** Only linked on a gameplay server providing Harbor-World. */
public record VoyagePractice(QuestEngine engine) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    public void school(wiki.creeper.harbor.fishing.api.event.FishingCastEvent event) {
        if (!event.school()) return;
        var p = event.getPlayer();
        var service =
                org.bukkit.Bukkit.getServicesManager()
                        .load(wiki.creeper.harbor.world.api.FishingSpotService.class);
        if (service != null
                && service.spotNear(
                                p, event.hook(), engine.balance().number("world.spot.radius", 6))
                        .filter(wiki.creeper.harbor.world.api.FishingSpot::hidden)
                        .isPresent())
            wiki.creeper.harbor.quest.service.Journey.record(engine, p, "hidden");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void launch(ShipSummonEvent event) {
        engine.signal(event.getPlayer(), "activity", event.ship().type().path(), 1);
        engine.progress(
                event.getPlayer(), "practice", o -> o.target().raw().equals("ship"), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void liked(wiki.creeper.harbor.world.api.event.PlotLikedEvent event) {
        engine.signal(event.getPlayer(), "activity", "activity/like", 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void treasure(TreasureClaimedEvent event) {
        if ("floating".equals(event.tier()) || "floating_barrel".equals(event.siteId())) {
            engine.signal(event.getPlayer(), "activity", "activity/flotsam", 1);
            return;
        }
        wiki.creeper.harbor.quest.service.Journey.record(engine, event.getPlayer(), "dig");
        engine.progress(
                event.getPlayer(), "practice", o -> o.target().raw().equals("treasure"), 1, false);
    }
}
