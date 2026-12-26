package wiki.creeper.harbor.quest.service;

import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.collection.api.event.RecordBrokenEvent;
import wiki.creeper.harbor.core.api.event.CurrencyChangedEvent;
import wiki.creeper.harbor.core.api.event.FurniturePlaceEvent;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.fishing.api.event.FishingCastEvent;
import wiki.creeper.harbor.jobs.api.event.CapstoneUsedEvent;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;

/** Activity signals that aren't ordinary quest objectives. Works on the lobby and island too. */
public record AchievementEvents(QuestEngine engine, AchievementManager achievements)
        implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void cast(FishingCastEvent e) {
        achievements.activity(e.getPlayer(), "activity/cast");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void caught(FishCaughtEvent e) {
        Player p = e.getPlayer();
        if (e.source() == CatchSource.ROD
                && engine.api
                        .parties()
                        .map(s -> s.membersOf(p.getUniqueId()).size() > 1)
                        .orElse(false)) {
            achievements.activity(p, "activity/party");
        }
    }

    // Quest and shop handlers consume successful NPC interactions at HIGH.
    @EventHandler(ignoreCancelled = true)
    public void meet(NpcInteractEvent e) {
        if (e.rightClick()) achievements.activity(e.player(), "meet/" + e.npc().id().name());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void record(RecordBrokenEvent e) {
        if (e.scope() == RecordBrokenEvent.Scope.SERVER)
            activity(e.player(), "activity/server_record");
        else if (e.previous() > 0 && e.size() > e.previous())
            activity(e.player(), "activity/record");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void capstone(CapstoneUsedEvent e) {
        activity(e.player(), "activity/capstone");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void place(FurniturePlaceEvent e) {
        var actor = e.player();
        if (actor != null) achievements.activity(actor, "activity/furnish");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void receipt(CurrencyChangedEvent e) {
        boolean matches =
                switch (e.reason()) {
                    case SEA_TRADE, TOURNAMENT_REWARD, DUNGEON_REWARD -> e.delta() > 0;
                    case REPAIR,
                            FORGE,
                            ROD_ENCHANT,
                            TRAP_SLOT_EXPAND,
                            HOUSING_DECOR,
                            HOUSING_EXPAND,
                            SHIP_PURCHASE,
                            SHIP_UPGRADE ->
                            e.delta() < 0;
                    default -> false;
                };
        if (matches) activity(e.player(), "receipt/" + e.reason().name().toLowerCase(Locale.ROOT));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void forged(wiki.creeper.harbor.fishing.api.event.EquipmentForgedEvent e) {
        achievements.activity(e.getPlayer(), (e.net() ? "forge/net_" : "forge/rod_") + e.level());
    }

    private void activity(UUID uuid, String target) {
        var p = Bukkit.getPlayer(uuid);
        if (p != null) achievements.activity(p, target);
    }
}
