package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.npc.api.event.DialogOptionSelectedEvent;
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

    private record Visit(NpcId npc, QuestId quest, int tick) {}

    private final Map<UUID, Visit> visits = new HashMap<>();
    private final QuestEngine engine;
    private final ReoIntro intro;
    private final QuestServices services;

    public LobbyQuestListener(QuestServices services) {
        this.engine = services.engine();
        this.services = services;
        this.intro = engine.intro;
        var _ = engine.tasks.timer(20, 20, engine.tracker()::flushBars);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (engine.api.players().get(p.getUniqueId()).isEmpty()) return;
        engine.payer().recover(p);
        refresh(p);
        intro.queue(p);
    }

    @EventHandler
    public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
        visits.remove(event.getPlayer().getUniqueId());
        intro.forget(event.getPlayer().getUniqueId());
        services.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void completed(wiki.creeper.harbor.quest.api.event.QuestCompletedEvent event) {
        if (!ReoIntro.includes(event.quest())) return;
        Player player = Bukkit.getPlayer(event.player());
        if (player != null) intro.queue(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerFlag(PlayerFlagChangedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null) {
            boolean dressed = event.value() != null && event.flag().equals("tutorial/reo_equipped");
            if (dressed) intro.closeGreeting(player);
            refresh(player);
            if (dressed) intro.queue(player);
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
        if (intro.interact(event, hp)) return;
        engine.npcTurnIn(player, hp, event.npc())
                .ifPresent(
                        def -> {
                            event.setCancelled(true);
                            var _ = engine.turnIn(player, def.id());
                        });
    }

    // Both the quick click and the first greeting option open the NPC's own counter synchronously.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onQuickCounter(NpcInteractEvent event) {
        if (event.rightClick() && !event.player().isSneaking()) {
            expectCounter(event.player(), event.npc());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCounterChoice(DialogOptionSelectedEvent event) {
        if (event.node().equals("greet") && event.option() == 0) {
            expectCounter(event.player(), event.npc());
        }
    }

    private void expectCounter(Player player, NpcId npc) {
        UUID id = player.getUniqueId();
        QuestId quest = PlazaLessons.COUNTERS.get(npc);
        if (quest != null && engine.state(id, quest) == QuestState.ACTIVE) {
            visits.put(id, new Visit(npc, quest, Bukkit.getCurrentTick()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCounterOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        UUID id = player.getUniqueId();
        Visit visit = visits.remove(id);
        if (visit == null
                || event.isCancelled()
                || visit.tick() != Bukkit.getCurrentTick()
                || engine.api.players().frozen(id)
                || !(event.getInventory().getHolder(false) instanceof Menu menu)) return;
        engine.progressWith(
                player,
                "talk",
                (def, objective) ->
                        def.lobby()
                                && def.id().equals(visit.quest())
                                && visit.npc().equals(def.startNpc())
                                && visit.npc().id().equals(objective.target().id())
                                && PlazaLessons.matches(
                                        objective, menu instanceof PagedMenu<?>, menu.size()),
                1,
                false);
    }

    /** Re-reads availability and the gauges (flag objectives) of the open lobby quests. */
    private void refresh(Player player) {
        UUID uuid = player.getUniqueId();
        Optional<HarborPlayer> found = engine.api.players().get(uuid);
        if (found.isEmpty()) {
            return;
        }
        engine.invalidate(uuid);
        services.achievements().refreshGauges(player);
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
