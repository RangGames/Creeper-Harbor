package wiki.creeper.harbor.social.fleet;

import org.bukkit.event.*;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.event.CollectionRegisteredEvent;
import wiki.creeper.harbor.core.api.FleetService;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.economy.api.event.ItemCraftedEvent;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;

public final class FleetEvents {
    private FleetEvents() {}

    public static void register(ModuleContext ctx, FleetService fleet) {
        ctx.listen(new Menu(ctx.api()));
        var plugins = org.bukkit.Bukkit.getPluginManager();
        if (plugins.isPluginEnabled("Harbor-Fishing")) ctx.listen(new Fishing(fleet));
        if (plugins.isPluginEnabled("Harbor-Economy")) ctx.listen(new Cooking(fleet));
        if (plugins.isPluginEnabled("Harbor-Collection")) ctx.listen(new Collection(fleet));
    }

    record Menu(wiki.creeper.harbor.core.api.HarborApi api) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void opened(wiki.creeper.harbor.core.api.event.FleetMenuOpenedEvent event) {
            wiki.creeper.harbor.social.QuestActivities.signal(
                    api, event.getPlayer(), "activity/fleet");
        }
    }

    record Fishing(FleetService fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void caught(FishCaughtEvent e) {
            if (e.source() == CatchSource.ROD && !e.released() && !e.capped())
                fleet.earn(
                        e.getPlayer().getUniqueId(),
                        "낚시",
                        1,
                        new FleetService.Catch(
                                e.fish().id().toString(),
                                e.fish().name(),
                                e.item().sizeCm(),
                                e.fish().grade() == wiki.creeper.harbor.common.model.Grade.LEGENDARY
                                        || e.fish().grade()
                                                == wiki.creeper.harbor.common.model.Grade.MYTHIC));
        }
    }

    record Cooking(FleetService fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void cook(ItemCraftedEvent e) {
            if (e.result().id().path().startsWith("item/food/"))
                fleet.earn(e.player(), "요리", e.amount());
        }
    }

    record Collection(FleetService fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void collect(CollectionRegisteredEvent e) {
            // A first-ever catch registers TOTAL and SEASON together. Only the latter
            // represents a new entry for this season, including returning collectors.
            if (e.scope() == CollectionScope.SEASON) fleet.earn(e.player(), "수집", 1);
        }
    }
}
