package wiki.creeper.harbor.social.fleet;

import org.bukkit.event.*;
import wiki.creeper.harbor.boss.api.event.BossEncounterEndEvent;
import wiki.creeper.harbor.collection.api.event.CollectionRegisteredEvent;
import wiki.creeper.harbor.economy.api.event.ItemCraftedEvent;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;

final class FleetEvents {
    private FleetEvents() {}

    record Fishing(Fleet fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void caught(FishCaughtEvent e) {
            if (e.source() == CatchSource.ROD && !e.released() && !e.capped())
                fleet.earn(
                        e.getPlayer().getUniqueId(),
                        "낚시",
                        1,
                        new FleetPlay.Catch(
                                e.fish().id().toString(), e.fish().name(), e.item().sizeCm()));
        }
    }

    record Cooking(Fleet fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void cook(ItemCraftedEvent e) {
            if (e.result().id().path().startsWith("item/food/"))
                fleet.earn(e.player(), "요리", e.amount());
        }
    }

    record Boss(Fleet fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void clear(BossEncounterEndEvent e) {
            if (e.cleared()) e.participants().forEach(u -> fleet.earn(u, "토벌", 1));
        }
    }

    record Collection(Fleet fleet) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void collect(CollectionRegisteredEvent e) {
            fleet.earn(e.player(), "수집", 1);
        }
    }
}
