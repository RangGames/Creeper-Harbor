package wiki.creeper.harbor.quest.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;

/**
 * Lobby quests (proposed): the lobby is otherwise view only, so only the few hooks quests marked
 * {@code lobby} need run there: flag objectives follow player flag changes, ready quests are turned
 * in at their NPC, and progress is checked again on join. Quests not marked lobby are left alone.
 * Main thread only.
 */
public final class LobbyQuestListener implements Listener {

    private final QuestEngine engine;

    public LobbyQuestListener(QuestServices services) {
        this.engine = services.engine();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerFlag(PlayerFlagChangedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null) {
            refresh(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onNpc(NpcInteractEvent event) {
        Player player = event.player();
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        for (QuestEntry e : hp.get(QuestEngine.COMPONENT).entries().values()) {
            if (e.state() != QuestState.READY) {
                continue;
            }
            Optional<QuestDef> def = engine.def(e.quest()).filter(QuestDef::lobby);
            if (def.isPresent()
                    && def.get().turnInNpc().map(event.npc()::equals).orElse(false)
                    && !engine.payer().completing(hp.uuid(), e.quest())) {
                event.setCancelled(true);
                var _ = engine.turnIn(player, e.quest());
                return;
            }
        }
    }

    /** Re-reads availability and the gauges (flag objectives) of the open lobby quests. */
    private void refresh(Player player) {
        UUID uuid = player.getUniqueId();
        Optional<HarborPlayer> found = engine.api.players().get(uuid);
        if (found.isEmpty()) {
            return;
        }
        engine.invalidate(uuid);
        for (Map.Entry<QuestDef, QuestEntry> e : engine.open(found.get())) {
            QuestDef def = e.getKey();
            if (def.lobby()) {
                engine.refreshGauges(player, def.id());
                engine.checkReady(player, def);
            }
        }
        engine.refreshMarkers(uuid);
    }
}
