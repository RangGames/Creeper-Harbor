package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.collection.api.event.AquariumDonatedEvent;
import wiki.creeper.harbor.collection.api.event.CollectionRegisteredEvent;
import wiki.creeper.harbor.collection.api.event.FishReleasedEvent;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.core.api.event.ServerFlagChangedEvent;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.fishing.api.event.RedCrabDefeatedEvent;
import wiki.creeper.harbor.fishing.api.event.TrapHarvestEvent;
import wiki.creeper.harbor.jobs.api.event.JobAdvanceCheckEvent;
import wiki.creeper.harbor.jobs.api.event.JobAdvancedEvent;
import wiki.creeper.harbor.jobs.api.event.JobLevelUpEvent;
import wiki.creeper.harbor.npc.api.event.AffinityLevelUpEvent;
import wiki.creeper.harbor.npc.api.event.CutsceneEndEvent;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
import wiki.creeper.harbor.npc.api.event.ReputationTierChangedEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.logic.CatchFacts;
import wiki.creeper.harbor.quest.logic.Matchers;
import wiki.creeper.harbor.season.api.event.DailyResetEvent;
import wiki.creeper.harbor.season.api.event.SeasonWeekChangedEvent;
import wiki.creeper.harbor.season.api.event.WeeklyResetEvent;

/**
 * Other modules' events → objective progress and requirement re-evaluation (docs 20 6.2
 * subscription table). All on the main thread.
 */
public final class QuestListener implements Listener {

    private final wiki.creeper.harbor.quest.ui.QuestDialogs dialogs;
    private final QuestServices services;
    private final QuestEngine engine;
    private final QuestScenes scenes;
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public QuestListener(
            QuestServices services, wiki.creeper.harbor.quest.ui.QuestDialogs dialogs) {
        this.dialogs = dialogs;
        this.services = services;
        this.engine = services.engine();
        this.scenes = new QuestScenes(engine);
    }

    // ------------------------------------------------------------------ Join

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        engine.migrate(hp);
        ReoIntro.onMainArrival(engine, player);
        services.expireBoards(player, Set.of(QuestType.DAILY, QuestType.WEEKLY, QuestType.COLLECT));
        services.recover(player);
        QuestData data = hp.get(QuestEngine.COMPONENT);
        if (data.tracked() == null) {
            engine.open(hp).stream()
                    .filter(e -> e.getKey().main())
                    .findFirst()
                    .or(() -> engine.open(hp).stream().findFirst())
                    .ifPresent(
                            e ->
                                    hp.set(
                                            QuestEngine.COMPONENT,
                                            hp.get(QuestEngine.COMPONENT)
                                                    .withTracked(e.getKey().id())));
        }
        engine.refreshGauges(player, null);
        wiki.creeper.harbor.core.api.InstanceProgress.OBJECTIVES.apply(
                engine.api,
                player,
                id -> {
                    if (id.hasPrefix("boss/")) {
                        engine.progress(player, "boss", o -> Matchers.matchesId(o, id), 1, false);
                    } else if (id.hasPrefix("item/food/")) {
                        engine.progress(player, "eat", o -> Matchers.matchesId(o, id), 1, false);
                        engine.progress(
                                player, "use_item", o -> Matchers.matchesId(o, id), 1, false);
                    }
                });
        // cutscene objectives missed by quitting during the cutscene are played again (docs 20 6.4
        // edge cases)
        engine.open(hp).forEach(e -> engine.startCutsceneObjective(player, e.getKey()));
        engine.open(hp).forEach(e -> engine.checkReady(player, e.getKey()));
        var _ =
                engine.tasks.later(
                        80,
                        () -> {
                            if (player.isOnline()
                                    && engine.api.players().get(player.getUniqueId()).isPresent())
                                Lessons.suggest(engine, player);
                        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        services.forget(event.getPlayer().getUniqueId());
        lastUse.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ Objectives

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRedCrab(RedCrabDefeatedEvent event) {
        engine.progress(event.getPlayer(), "red_crab", o -> true, 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCatch(FishCaughtEvent event) {
        FishDef fish = event.fish();
        var item = event.item();
        CatchFacts facts =
                CatchFacts.fish(
                        fish.id(),
                        fish.grade(),
                        event.region(),
                        item.quality().stars(),
                        item.sizeCm(),
                        event.source() == CatchSource.TRAP);
        engine.progress(event.getPlayer(), "catch", o -> Matchers.matchesFish(o, facts), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGift(wiki.creeper.harbor.npc.api.event.GiftGivenEvent event) {
        engine.progress(event.player(), "practice", o -> o.target().raw().equals("gift"), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTrap(TrapHarvestEvent event) {
        if (!event.fish().isEmpty())
            engine.progress(
                    event.getPlayer(), "practice", o -> o.target().raw().equals("trap"), 1, false);
        for (HarborItem.Fish item : event.fish()) {
            engine.snapshot()
                    .get(FishDef.TYPE, item.species().id())
                    .ifPresent(
                            fish -> {
                                CatchFacts facts =
                                        CatchFacts.fish(
                                                fish.id(),
                                                fish.grade(),
                                                event.region(),
                                                item.quality().stars(),
                                                item.sizeCm(),
                                                true);
                                engine.progress(
                                        event.getPlayer(),
                                        "catch",
                                        o -> Matchers.matchesFish(o, facts),
                                        1,
                                        false);
                            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDonate(AquariumDonatedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) {
            return;
        }
        var region =
                engine.snapshot()
                        .get(FishDef.TYPE, event.fish().id())
                        .map(FishDef::region)
                        .orElse(null);
        CatchFacts facts =
                CatchFacts.fish(
                        event.fish(), event.grade(), region, event.quality().stars(), 0, false);
        engine.progress(player, "donate", o -> Matchers.matchesFish(o, facts), 1, false);
    }

    /** Release objective (the climax ritual, /방류 after climax_done). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRelease(FishReleasedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) {
            return;
        }
        var region =
                engine.snapshot()
                        .get(FishDef.TYPE, event.fish().id())
                        .map(FishDef::region)
                        .orElse(null);
        CatchFacts facts =
                CatchFacts.fish(event.fish(), event.grade(), region, 1, event.size(), false);
        engine.progress(player, "release", o -> Matchers.matchesFish(o, facts), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCollection(CollectionRegisteredEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null) {
            engine.invalidate(event.player());
            engine.refreshGauges(player, null);
        }
    }

    /**
     * Handles talk objectives (no node) and completion turn-ins first (docs 20 5.2
     * NpcInteractEvent).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onNpc(NpcInteractEvent event) {
        Player player = event.player();
        var npc = event.npc();
        UUID id = player.getUniqueId();
        var before =
                npc.equals(TutorialStep.BAWI.destination())
                                && engine.tracker().guides.covers(id, FirstVoyage.DRIFT)
                        ? engine.data(id).entries().get(FirstVoyage.DRIFT)
                        : null;
        engine.progressWith(
                player,
                "talk",
                (d, o) ->
                        o.node() == null
                                && QuestEngine.npcOf(d, o).map(npc::equals).orElse(false)
                                && !scenes.scripted(d, o),
                1,
                false);
        HarborPlayer hp = engine.api.players().get(player);
        var ready = engine.npcTurnIn(player, hp, npc);
        if (ready.isPresent()) {
            event.setCancelled(true);
            QuestDef def = ready.get();
            if (def.objectives().stream().anyMatch(o -> o.type().equals("deliver"))) {
                dialogs.npcProgress(player, def, npc, true);
            } else {
                var _ = engine.turnIn(player, def.id());
            }
        } else if (scenes.open(player, hp, npc)) {
            event.setCancelled(true);
        } else if (before != null
                && TutorialStep.greetedGuild(
                        before, engine.data(id).entries().get(FirstVoyage.DRIFT))) {
            // The guided greeting is the entire exchange. The guild's regular menu would hide
            // Hansol's directions until the player walked out of the conversation.
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCutscene(CutsceneEndEvent event) {
        if (!event.result().completed()) {
            return;
        }
        HarborId id = event.cutscene();
        engine.progress(event.player(), "cutscene", o -> Matchers.matchesId(o, id), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        // Empty air clicks may be pre-cancelled by the server. Never count hitting a block.
        if (event.getHand() == EquipmentSlot.HAND && event.getAction() == Action.LEFT_CLICK_AIR) {
            services.fieldwork.tap(event.getPlayer());
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND
                || (event.getAction() != Action.RIGHT_CLICK_AIR
                        && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        var stack = event.getItem();
        // Starting to eat or cancelling midway must never count as consumption.
        if (stack == null
                || stack.isEmpty()
                || stack.hasData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE))
            return;
        useItem(event.getPlayer(), stack, false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        useItem(event.getPlayer(), event.getItem(), true);
    }

    private void useItem(Player player, ItemStack stack, boolean consumed) {
        var index = engine.index(engine.api.players().get(player));
        boolean use = index.containsKey("use_item") || engine.achievementWants("use_item");
        boolean meal = consumed && (index.containsKey("eat") || engine.achievementWants("eat"));
        if (!use && !meal) return;
        var item = engine.api.items().read(stack).orElse(null);
        if (!(item instanceof HarborItem.Plain plain)) return;
        var id = plain.id().id();
        if (meal && id.hasPrefix("item/food/")) {
            engine.progress(player, "eat", o -> Matchers.matchesId(o, id), 1, false);
        }
        if (!use) return;
        if (!consumed) {
            long now = System.currentTimeMillis();
            if (now - lastUse.getOrDefault(player.getUniqueId(), 0L) < 500) return;
            lastUse.put(player.getUniqueId(), now);
        }
        engine.progress(player, "use_item", o -> Matchers.matchesId(o, id), 1, false);
    }

    // ------------------------------------------------------------------ Requirement re-evaluation

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLevel(JobLevelUpEvent event) {
        refresh(event.player());
    }

    @EventHandler(ignoreCancelled = true)
    public void verifyAdvancement(JobAdvanceCheckEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null || !engine.payer().readyToAdvance(player, event.tier().level())) {
            event.setCancelled(true);
            return;
        }
        event.setExam(() -> engine.payer().prepareExam(player, event.tier().level()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvance(JobAdvancedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null) {
            refresh(event.player());
            services.onJobAdvanced(player, event.tier().level());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAffinity(AffinityLevelUpEvent event) {
        refresh(event.player());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReputation(ReputationTierChangedEvent event) {
        refresh(event.player());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerFlag(PlayerFlagChangedEvent event) {
        refresh(event.player());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerFlag(ServerFlagChangedEvent event) {
        engine.invalidateAll();
        for (Player p : Bukkit.getOnlinePlayers()) {
            engine.refreshGauges(p, null);
            engine.refreshMarkers(p.getUniqueId());
        }
    }

    private void refresh(UUID uuid) {
        engine.invalidate(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            engine.refreshGauges(player, null);
            engine.refreshMarkers(uuid);
        }
    }

    // ------------------------------------------------------------------ Season clock

    @EventHandler
    public void onDaily(DailyResetEvent event) {
        engine.invalidateAll();
        Bukkit.getOnlinePlayers().forEach(p -> services.expireBoards(p, Set.of(QuestType.DAILY)));
    }

    @EventHandler
    public void onWeekly(WeeklyResetEvent event) {
        engine.invalidateAll();
        Bukkit.getOnlinePlayers()
                .forEach(
                        p -> services.expireBoards(p, Set.of(QuestType.WEEKLY, QuestType.COLLECT)));
    }

    /**
     * Week change: quests in progress stay as they are; only the LOCKED cache is recomputed and
     * newly opened quests are announced.
     */
    @EventHandler
    public void onWeek(SeasonWeekChangedEvent event) {
        engine.invalidateAll();
        for (Player p : Bukkit.getOnlinePlayers()) {
            HarborPlayer hp = engine.api.players().get(p);
            for (QuestDef def : engine.defs()) {
                if (def.requires().week() == event.week()
                        && def.type() != QuestType.HIDDEN
                        && engine.avail(hp, def).state() == QuestState.AVAILABLE) {
                    engine.api
                            .messages()
                            .send(p, "quest.week_opened", Placeholder.unparsed("name", def.name()));
                }
            }
            engine.refreshMarkers(p.getUniqueId());
        }
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        engine.invalidateAll();
        int changed = 0;
        int orphaned = 0;
        for (HarborPlayer hp : engine.api.players().online()) {
            QuestEngine.MigrationReport r = engine.migrate(hp);
            changed += r.changed();
            orphaned += r.orphaned();
            engine.refreshMarkers(hp.uuid());
        }
        if (changed > 0 || orphaned > 0) {
            engine.log.info("퀘스트 리로드: 진행 이전 {}건, 정의가 사라진 진행 {}건 (행은 남김)", changed, orphaned);
        }
    }
}
