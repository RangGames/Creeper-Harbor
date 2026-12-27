package wiki.creeper.harbor.quest.service;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiPredicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.api.event.QuestProgressEvent;
import wiki.creeper.harbor.quest.api.event.QuestReadyEvent;
import wiki.creeper.harbor.quest.api.event.QuestStateChangedEvent;
import wiki.creeper.harbor.quest.content.CutsceneAt;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.TaleMemory;

/**
 * Objective progress (docs 20 6.4 applying progress): looks only at quests of that type in the
 * inverted index, updates memory → QuestProgressEvent → action bar → write-behind queue. Gauge
 * objectives (level, reputation, affinity, collection, flags) are set to the current value, and the
 * quest moves to READY when all objectives are filled. Main thread only.
 */
final class ObjectiveProgressor {

    private final QuestEngine engine;

    ObjectiveProgressor(QuestEngine engine) {
        this.engine = engine;
    }

    /**
     * @param gauge if true, set to the reached value (value)
     */
    void progressWith(
            Player player,
            String type,
            BiPredicate<QuestDef, Objective> match,
            int amount,
            boolean gauge) {
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        List<QuestId> candidates = engine.index(hp).get(type);
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        for (QuestId id : List.copyOf(candidates)) {
            progressQuest(player, hp, id, type, match, amount, gauge);
        }
    }

    /** Advances one quest. true if it progressed. */
    boolean progressQuest(
            Player player,
            HarborPlayer hp,
            QuestId id,
            String type,
            BiPredicate<QuestDef, Objective> match,
            int amount,
            boolean gauge) {
        return progressQuest(player, hp, id, type, match, amount, gauge, 0);
    }

    boolean answer(Player player, QuestId id, String key, int side) {
        return progressQuest(
                player,
                engine.api.players().get(player),
                id,
                "talk",
                (d, o) -> o.key().equals(key),
                1,
                false,
                side);
    }

    private boolean progressQuest(
            Player player,
            HarborPlayer hp,
            QuestId id,
            String type,
            BiPredicate<QuestDef, Objective> match,
            int amount,
            boolean gauge,
            int side) {
        QuestEntry entry = hp.get(QuestEngine.COMPONENT).entries().get(id);
        Optional<QuestDef> found = engine.def(id);
        if (entry == null || found.isEmpty() || entry.state() != QuestState.ACTIVE) {
            return false;
        }
        QuestDef def = found.get();
        if (!engine.runsHere(def)) return false;
        // A cached objective ID can outlive its daily or weekly board until the next clock check.
        if (!engine.inCurrentCycle(def, entry)) return false;
        Progress progress = entry.progress();
        boolean changed = false;
        List<String> completedKeys = new ArrayList<>();
        for (Objective o : QuestMachine.current(def, progress)) {
            if (!o.type().equals(type) || !match.test(def, o)) {
                continue;
            }
            QuestMachine.Step step =
                    gauge
                            ? QuestMachine.set(def, progress, o.key(), amount)
                            : QuestMachine.add(def, progress, o.key(), amount);
            if (!step.changed()) {
                continue;
            }
            progress =
                    side == 0 ? step.progress() : TaleMemory.record(step.progress(), o.key(), side);
            changed = true;
            completedKeys.addAll(step.completedKeys());
            int value = progress.count(o.key());
            Bukkit.getPluginManager()
                    .callEvent(new QuestProgressEvent(player, id, o.key(), value, o.count()));
            engine.tracker().progressed(player, def, o, value);
        }
        if (!changed) {
            return false;
        }
        boolean ready = QuestMachine.ready(def, progress);
        QuestState next = QuestMachine.afterProgress(entry.state(), ready);
        QuestEntry updated = new QuestEntry(id, entry.season(), next, progress);
        engine.put(hp, hp.get(QuestEngine.COMPONENT).with(updated));
        engine.saveLater(hp.uuid(), updated);
        if (def.main() && type.equals("cutscene")) {
            // Do not leave the watched objective waiting for the next periodic batch.
            UUID uuid = hp.uuid();
            var _ =
                    flushScene(uuid, id)
                            .whenComplete(
                                    (v, ex) -> {
                                        if (ex != null)
                                            engine.log.warn(
                                                    "컷씬 완료 진행도 저장을 다시 시도합니다: {} {}", uuid, id, ex);
                                    });
        }
        for (String key : completedKeys) {
            HarborId cutscene = def.cutscene();
            if (cutscene != null
                    && def.cutsceneAt().kind() == CutsceneAt.Kind.OBJECTIVE
                    && key.equals(def.cutsceneAt().objectiveKey())) {
                playCutscene(player, cutscene);
            }
        }
        if (next == QuestState.READY) {
            onReady(player, def);
        } else {
            // the next objective may already be filled (gauge, flag); a cutscene objective plays
            // right away
            refreshGauges(player, id);
            startCutsceneObjective(player, def);
        }
        return true;
    }

    /**
     * Quests with no tracked objectives or already filled ones (delivery-only requests etc.) go
     * straight to READY.
     */
    void checkReady(Player player, QuestDef def) {
        HarborPlayer hp = engine.api.players().get(player);
        QuestEntry e = hp.get(QuestEngine.COMPONENT).entries().get(def.id());
        if (e == null
                || e.state() != QuestState.ACTIVE
                || !engine.inCurrentCycle(def, e)
                || !QuestMachine.ready(def, e.progress())) {
            return;
        }
        QuestEntry updated = e.withState(QuestState.READY);
        engine.put(hp, hp.get(QuestEngine.COMPONENT).with(updated));
        engine.saveLater(hp.uuid(), updated);
        onReady(player, def);
    }

    void onReady(Player player, QuestDef def) {
        Bukkit.getPluginManager()
                .callEvent(
                        new QuestStateChangedEvent(
                                player.getUniqueId(),
                                def.id(),
                                QuestState.ACTIVE,
                                QuestState.READY));
        Bukkit.getPluginManager().callEvent(new QuestReadyEvent(player, def.id()));
        String npc =
                def.turnInNpc()
                        .map(n -> QuestEngine.plain(engine.deps.npcs().displayName(player, n)))
                        .orElse("");
        // The final exchange already has the player at the recipient and pays out immediately.
        boolean reporting =
                def.id().id().path().startsWith("quest/region/tale_")
                        && def.objective("home").isPresent();
        if (!reporting && engine.payer().hasDeliveryItems(player, def))
            engine.notifier().ready(player, def, npc);
        engine.refreshMarkers(player.getUniqueId());
        if (def.turnInNpc().isEmpty()
                && def.rewards().jobAdvance() == 0
                && !QuestEngine.hasDeliver(def)) {
            // quests without a turn-in NPC (board requests etc.) complete immediately
            var _ = engine.payer().turnIn(player, def.id());
        }
    }

    /**
     * Sets gauge and flag objectives to the current value (on accept, join, level up, collection
     * entry, flag change).
     */
    void refreshGauges(Player player, @Nullable QuestId only) {
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        UUID uuid = hp.uuid();
        for (int guard = 0; guard < 8; guard++) {
            boolean any = false;
            for (Map.Entry<QuestDef, QuestEntry> e : engine.open(hp)) {
                QuestDef def = e.getKey();
                if ((only != null && !only.equals(def.id()))
                        || e.getValue().state() != QuestState.ACTIVE) {
                    continue;
                }
                for (Objective o : QuestMachine.current(def, e.getValue().progress())) {
                    int value = gaugeValue(hp, uuid, def, o);
                    if (value < 0) {
                        continue;
                    }
                    String key = o.key();
                    any |=
                            progressQuest(
                                    player,
                                    hp,
                                    def.id(),
                                    o.type(),
                                    (d, x) -> x.key().equals(key),
                                    value,
                                    true);
                }
            }
            if (!any) {
                return;
            }
        }
    }

    /** Current value (-1 if not a gauge objective). */
    int gaugeValue(HarborPlayer hp, UUID uuid, QuestDef def, Objective o) {
        return switch (o.type()) {
            case "job_level" -> hp.level();
            case "job_tier" -> hp.jobTier().level();
            case "reputation" -> engine.deps.reputation().tier(uuid);
            case "affinity" ->
                    QuestEngine.npcOf(def, o)
                            .map(n -> engine.deps.affinity().level(uuid, n))
                            .orElse(0);
            case "collection" -> {
                HarborId region = o.target().kind() == Target.Kind.REGION ? o.target().id() : null;
                double percent =
                        engine.deps
                                .collection()
                                .percent(
                                        uuid,
                                        o.scope().equals("total")
                                                ? CollectionScope.TOTAL
                                                : CollectionScope.SEASON,
                                        region == null ? null : new RegionId(region));
                yield (int) Math.floor(percent);
            }
            case "flag" -> {
                String flag = o.target().raw();
                boolean on =
                        o.server()
                                ? engine.api.flags().hasServer(flag)
                                : engine.api.flags().hasPlayer(uuid, flag);
                yield on ? o.count() : 0;
            }
            default -> -1;
        };
    }

    /**
     * If the current objective is a cutscene, plays it (a cutscene that blocks progress; watching
     * to the end advances via CutsceneEndEvent).
     */
    void startCutsceneObjective(Player player, QuestDef def) {
        if (engine.isViewOnly() || pending.contains(player)) return;
        var scene = currentScene(player, def);
        scene.ifPresent(id -> schedule(player, def, id, 0));
    }

    // Two successive connections for one UUID can have equal Player objects.
    private final java.util.Set<Player> pending =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private Optional<HarborId> currentScene(Player player, QuestDef def) {
        if (!engine.runsHere(def)
                || (FirstVoyage.DRIFT.equals(def.id())
                        && !engine.tracker().worldId(player.getWorld()).equals("harbor_main")))
            return Optional.empty();
        QuestEntry entry = engine.data(player.getUniqueId()).entries().get(def.id());
        if (entry == null || entry.state() != QuestState.ACTIVE) return Optional.empty();
        for (Objective objective : QuestMachine.current(def, entry.progress())) {
            if (objective.type().equals("cutscene"))
                return Optional.ofNullable(objective.target().id());
        }
        return Optional.empty();
    }

    private void schedule(Player player, QuestDef def, HarborId id, int attempt) {
        UUID uuid = player.getUniqueId();
        if (!pending.add(player)) return;
        var _ =
                engine.tasks.later(
                        20,
                        () -> {
                            if (!pending.remove(player)
                                    || !player.isOnline()
                                    || engine.api.players().frozen(uuid)
                                    || currentScene(player, def).filter(id::equals).isEmpty())
                                return;
                            var guide = guide(player, def);
                            // On reconnect the guided prologue must wait for the arrival screen
                            // too.
                            if (guide != null && guide.waiting) {
                                schedule(player, def, id, attempt);
                                return;
                            }
                            var scenes = engine.deps.cutscenes();
                            if (scenes.playing(player).filter(id::equals).isPresent()) return;
                            if (player.isDead()
                                    || player.isInsideVehicle()
                                    || engine.deps.dialogs().session(player).isPresent()
                                    || player.getOpenInventory().getType()
                                            != org.bukkit.event.inventory.InventoryType.CRAFTING
                                    || engine.deps.fishing().isFishing(uuid)
                                    || engine.deps.npcs().busyReason(player).isPresent()) {
                                retry(player, def, id, attempt);
                                return;
                            }
                            var playing =
                                    def.main()
                                            ? scenes.playRequired(
                                                    player, id, saveBeforeScene(uuid, def.id()))
                                            : scenes.play(player, id);
                            var _ =
                                    playing.whenCompleteAsync(
                                            (result, error) -> {
                                                if (!player.isOnline()
                                                        || currentScene(player, def)
                                                                .filter(id::equals)
                                                                .isEmpty()) return;
                                                if (error != null) {
                                                    engine.log.warn(
                                                            "Quest scene failed for {} {}",
                                                            uuid,
                                                            id,
                                                            error);
                                                    interrupted(player, def);
                                                } else if (result
                                                        == wiki.creeper.harbor.npc.api
                                                                .CutsceneResult.BUSY) {
                                                    retry(player, def, id, attempt);
                                                } else if (!result.completed()) {
                                                    interrupted(player, def);
                                                }
                                            },
                                            engine.tasks.main());
                        });
    }

    private VoyageGuides.@Nullable Guide guide(Player player, QuestDef def) {
        return FirstVoyage.DRIFT.equals(def.id())
                ? engine.tracker().guides.get(player.getUniqueId())
                : null;
    }

    private void interrupted(Player player, QuestDef def) {
        var guide = guide(player, def);
        if (guide != null) guide.interruptIntro();
        else engine.api.messages().send(player, "voyage.interrupted");
    }

    private CompletableFuture<Void> saveBeforeScene(UUID uuid, QuestId quest) {
        // Re-enqueue the current snapshot even on a retry after a failed periodic batch.
        QuestEntry current = engine.data(uuid).entries().get(quest);
        if (current == null || current.state() != QuestState.ACTIVE) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Missing active quest: " + quest));
        }
        engine.saveLater(uuid, current);
        return flushScene(uuid, quest);
    }

    /**
     * Drain this objective's queued writes in order, off the tick thread. SQL failures are
     * requeued.
     */
    private CompletableFuture<Void> flushScene(UUID uuid, QuestId quest) {
        var queue = engine.api.writeBehind();
        return engine.tasks.async(
                () -> {
                    try {
                        queue.flushNow(QuestEngine.queueKey(uuid, quest));
                    } catch (SQLException e) {
                        throw new CompletionException(e);
                    }
                });
    }

    private void retry(Player player, QuestDef def, HarborId id, int attempt) {
        if (attempt < engine.balance().integer("quest.tutorial.scene_wait_seconds", 30)) {
            schedule(player, def, id, attempt + 1);
            return;
        }
        // A menu or fishing session can outlive the retry window. The regular guide tick will
        // check readiness again without repeatedly starting a cutscene or issuing notices.
        var guide = guide(player, def);
        if (guide != null) guide.resetIntro();
        else interrupted(player, def);
    }

    void playCutscene(Player player, HarborId cutscene) {
        if (!engine.deps.cutscenes().exists(cutscene)) {
            engine.log.warn("컷씬이 없습니다: {}", cutscene);
            return;
        }
        var _ = engine.deps.cutscenes().play(player, cutscene);
    }
}
