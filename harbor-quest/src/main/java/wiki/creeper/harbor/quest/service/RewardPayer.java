package wiki.creeper.harbor.quest.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.AquariumDelivery;
import wiki.creeper.harbor.common.db.SqlFunction;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.item.FishLedger;
import wiki.creeper.harbor.jobs.api.AdvanceResult;
import wiki.creeper.harbor.jobs.api.event.JobAdvanceCheckEvent;
import wiki.creeper.harbor.npc.api.ReputationSource;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.api.event.QuestStateChangedEvent;
import wiki.creeper.harbor.quest.content.BoardRules;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.data.QuestRepository;
import wiki.creeper.harbor.quest.logic.DeliverPlan;
import wiki.creeper.harbor.quest.logic.Progress;

/**
 * Turn-in and rewards (docs 20 6.4 accept · complete). Order:
 *
 * <ol>
 *   <li>Main: check READY, recheck and remove deliver items, COMPLETING
 *   <li>Virtual thread (one transaction): unique-ID registry state change + quest_progress
 *       COMPLETED, grant reservation and overflow mail
 *   <li>Currency: CurrencyService.give(QUEST_REWARD, reference ID) — the ledger unique key blocks
 *       duplicates
 *   <li>Main: experience, affinity, hints and items (grant), reputation, flags, titles and
 *       chronicle (idempotent), then done in paid when all are finished
 *   <li>QuestCompletedEvent, sound, cutscene_at: complete cutscene
 * </ol>
 *
 * If step 2 fails, the items are returned and the quest goes back to READY. If the player
 * disconnects before delivery, release only the grant reservation. Committed letters remain
 * credited. Recovery checks the exact completed row before reserving anything again.
 */
public final class RewardPayer {

    private final QuestEngine engine;
    private final Set<String> completing = new HashSet<>();

    private final Map<String, CompletableFuture<Void>> settling = new HashMap<>();

    // Only the specific delivery shown in the valuables dialog is authorized.
    private record Consent(QuestId quest, Map<Integer, ItemStack> stacks) {
        static Consent capture(Player player, QuestDef def, DeliverPlan.Result plan) {
            Map<Integer, ItemStack> selected = new HashMap<>();
            for (int slot : plan.take().keySet()) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (stack != null) selected.put(slot, stack.clone());
            }
            return new Consent(def.id(), selected);
        }
    }

    private final Map<UUID, Consent> approved = new HashMap<>();
    private final RewardGrants grants;
    private final ItemDelivery delivery;
    private final CompletionEffects effects;
    private final DeliverCheck deliverCheck;

    RewardPayer(QuestEngine engine) {
        this.engine = engine;
        this.grants = new RewardGrants(engine);
        this.delivery = new ItemDelivery(engine);
        this.effects = new CompletionEffects(engine);
        this.deliverCheck = new DeliverCheck(engine);
    }

    ItemDelivery delivery() {
        return delivery;
    }

    CompletionEffects effects() {
        return effects;
    }

    private static String key(UUID uuid, QuestId quest) {
        return uuid + "|" + quest;
    }

    public boolean completing(UUID uuid, QuestId quest) {
        return completing.contains(key(uuid, quest));
    }

    /**
     * Server move during a turn-in: waits for the completion transaction in progress (Core
     * HandoffBlocker delay).
     */
    HandoffBlocker.Verdict handoff(Player player) {
        String prefix = player.getUniqueId() + "|";
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        settling.forEach(
                (k, f) -> {
                    if (k.startsWith(prefix)) {
                        pending.add(f);
                    }
                });
        if (pending.isEmpty()) {
            return HandoffBlocker.ALLOW;
        }
        return new HandoffBlocker.Delay(
                CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)));
    }

    // ------------------------------------------------------------------ Reward snapshot

    /**
     * Fixes currency and reputation at accept time (request gold depends on the highest unlocked
     * region and is fixed to the value at accept time).
     */
    Progress.Snapshot snapshot(HarborPlayer hp, QuestDef def) {
        Rewards r = def.rewards();
        if (!def.type().board()) {
            return new Progress.Snapshot(
                    Math.max(0, r.gold()),
                    Math.max(0, r.mulbineul()),
                    Math.max(0, r.reputation()),
                    Math.max(0, r.exp()),
                    null);
        }
        BoardRules rules = engine.boardRules();
        BoardRules.Slot slot = rules.slot(def.type());
        Optional<RegionId> highest = engine.highestRegion(hp.uuid());
        long tableGold =
                rules.gold(highest.orElse(null))
                        .map(
                                g ->
                                        switch (def.type()) {
                                            case DAILY -> g.daily();
                                            case WEEKLY -> g.weekly();
                                            default -> 0L;
                                        })
                        .orElse(0L);
        return new Progress.Snapshot(
                r.gold() >= 0 ? r.gold() : tableGold,
                r.mulbineul() >= 0 ? r.mulbineul() : slot.mulbineul(),
                r.reputation() >= 0 ? r.reputation() : slot.reputation(),
                Math.max(0, r.exp()),
                highest.map(RegionId::toString).orElse(null));
    }

    static ReputationSource source(QuestType type) {
        return switch (type) {
            case MAIN -> ReputationSource.MAIN_STORY;
            case REGION -> ReputationSource.REGION_QUEST;
            case DAILY -> ReputationSource.DAILY_REQUEST;
            case WEEKLY -> ReputationSource.WEEKLY_REQUEST;
            case COLLECT -> ReputationSource.COLLECT_REQUEST;
            default -> ReputationSource.OTHER;
        };
    }

    // ------------------------------------------------------------------ Turn-in

    /**
     * Read-only preflight. The actual hand-in still validates the inventory and confirms valuables.
     */
    boolean hasDeliveryItems(Player player, QuestDef def) {
        return !QuestEngine.hasDeliver(def) || deliverCheck.plan(player, def).ok();
    }

    private Optional<QuestDef> exam(Player player, int tier) {
        HarborPlayer hp = engine.api.players().get(player);
        for (var pair : engine.open(hp)) {
            QuestDef def = pair.getKey();
            if (def.rewards().jobAdvance() == tier
                    && pair.getValue().state() == QuestState.READY
                    && engine.runsHere(def)
                    && !completing(hp.uuid(), def.id())) return Optional.of(def);
        }
        return Optional.empty();
    }

    boolean readyToAdvance(Player player, int tier) {
        return exam(player, tier)
                .map(
                        def -> {
                            DeliverPlan.Result plan = deliverCheck.plan(player, def);
                            if (!plan.ok()) deliverCheck.explainMissing(player, def, plan);
                            return plan.ok();
                        })
                .orElse(false);
    }

    Optional<JobAdvanceCheckEvent.Submission> prepareExam(Player player, int tier) {
        if (!player.isOnline() || engine.api.players().frozen(player.getUniqueId()))
            return Optional.empty();
        if (engine.isBusy(player.getUniqueId())) return Optional.empty();
        return exam(player, tier)
                .filter(
                        def -> {
                            var plan = deliverCheck.plan(player, def);
                            // The selector can stay open while inventory contents change.
                            return allowed(player, def, plan, approved.get(player.getUniqueId()));
                        })
                .map(def -> prepare(player, def, true));
    }

    CompletableFuture<Boolean> turnIn(Player player, QuestId quest) {
        HarborPlayer hp = engine.api.players().get(player.getUniqueId()).orElse(null);
        if (hp == null || !current(player, hp)) return CompletableFuture.completedFuture(false);
        Optional<QuestDef> found = engine.def(quest);
        QuestEntry entry = hp.get(QuestEngine.COMPONENT).entries().get(quest);
        if (found.isEmpty() || entry == null) {
            engine.api.messages().send(player, "quest.error.not_active");
            return CompletableFuture.completedFuture(false);
        }
        QuestDef def = found.get();
        if (completing(hp.uuid(), quest) || settling.containsKey(key(hp.uuid(), quest))) {
            return CompletableFuture.completedFuture(false);
        }
        if (entry.state() != QuestState.READY) {
            engine.api.messages().send(player, "quest.error.not_ready");
            return CompletableFuture.completedFuture(false);
        }
        DeliverPlan.Result plan = deliverCheck.plan(player, def);
        if (!plan.ok()) {
            deliverCheck.explainMissing(player, def, plan);
            return CompletableFuture.completedFuture(false);
        }
        if (plan.precious()) {
            Consent consent = Consent.capture(player, def, plan);
            CompletableFuture<Boolean> result = new CompletableFuture<>();
            engine.api
                    .dialogs()
                    .confirm(
                            player,
                            engine.api.messages().get("quest.deliver.confirm_title"),
                            List.of(
                                    engine.api
                                            .messages()
                                            .get(
                                                    "quest.deliver.confirm_body",
                                                    Placeholder.unparsed("name", def.name()))),
                            engine.api.messages().get("quest.deliver.yes"),
                            engine.api.messages().get("quest.deliver.no"),
                            ok -> {
                                if (ok
                                        && current(player, hp)
                                        && entry.equals(
                                                hp.get(QuestEngine.COMPONENT).entries().get(quest))
                                        && engine.def(quest).filter(def::equals).isPresent()
                                        && allowed(
                                                player,
                                                def,
                                                deliverCheck.plan(player, def),
                                                consent)) {
                                    var _ =
                                            submit(player, hp, def, consent)
                                                    .whenComplete(
                                                            (r, e) ->
                                                                    result.complete(
                                                                            Boolean.TRUE.equals(
                                                                                    r)));
                                } else {
                                    result.complete(false);
                                }
                            });
            return result;
        }
        return submit(player, hp, def, null);
    }

    private boolean allowed(
            Player player, QuestDef def, DeliverPlan.Result plan, @Nullable Consent consent) {
        if (!plan.ok()) {
            deliverCheck.explainMissing(player, def, plan);
            return false;
        }
        if (consent == null ? !plan.precious() : consent.equals(Consent.capture(player, def, plan)))
            return true;
        engine.api.messages().send(player, "quest.deliver.changed");
        return false;
    }

    private CompletableFuture<Boolean> submit(
            Player player, HarborPlayer hp, QuestDef def, @Nullable Consent consent) {
        int advance = def.rewards().jobAdvance();
        // Older paid exams can still be submitted without opening a second payment.
        if (advance > 0 && hp.jobTier().level() < advance) {
            var request = engine.deps.jobs().requestAdvance(player, JobTier.of(advance));
            if (consent != null && !request.isDone()) {
                approved.put(hp.uuid(), consent);
                var _ = request.whenComplete((value, error) -> approved.remove(hp.uuid(), consent));
            }
            return request.thenApplyAsync(
                    result -> {
                        if (result != AdvanceResult.OK) {
                            engine.api
                                    .messages()
                                    .send(
                                            player,
                                            "quest.job.advance_"
                                                    + result.name()
                                                            .toLowerCase(java.util.Locale.ROOT));
                        }
                        return result == AdvanceResult.OK;
                    },
                    engine.tasks.main());
        }
        return complete(player, def, true);
    }

    /** An admin tier change can also finish a ready exam. Paid exams are already in flight. */
    void onJobAdvanced(Player player, int tier) {
        HarborPlayer hp = engine.api.players().get(player);
        for (QuestEntry e : hp.get(QuestEngine.COMPONENT).entries().values()) {
            if (e.state() != QuestState.READY || completing(hp.uuid(), e.quest())) {
                continue;
            }
            engine.def(e.quest())
                    .filter(d -> d.rewards().jobAdvance() == tier)
                    .ifPresent(
                            d -> {
                                // Admin tier changes are not consent to submit a unique fish.
                                if (!deliverCheck.plan(player, d).precious()) {
                                    var _ = complete(player, d, true);
                                }
                            });
        }
    }

    @SuppressWarnings("ReferenceEquality") // A new session can compare equal by UUID.
    private boolean current(Player player, HarborPlayer hp) {
        return player.isOnline()
                && Bukkit.getPlayer(hp.uuid()) == player
                && engine.api.players().get(hp.uuid()).orElse(null) == hp
                && !engine.api.players().frozen(hp.uuid());
    }

    /** Keep both quit saves and cross-server moves behind pending payments, including recovery. */
    private CompletableFuture<Void> hold(UUID uuid, QuestId quest) {
        String id = key(uuid, quest);
        CompletableFuture<Void> future = new CompletableFuture<>();
        settling.put(id, future);
        engine.api.players().holdSession(uuid, future);
        var _ =
                future.whenCompleteAsync(
                        (v, e) -> settling.remove(id, future), engine.tasks.main());
        return future;
    }

    private void settle(
            Player player,
            QuestDef def,
            QuestEntry entry,
            @Nullable RewardItems fresh,
            CompletableFuture<Void> hold) {
        try {
            var _ =
                    grants.pay(player, def, entry, fresh)
                            .whenComplete(
                                    (v, error) -> {
                                        if (error != null)
                                            engine.log.error(
                                                    "퀘스트 보상 정산 실패: {} {}",
                                                    player.getUniqueId(),
                                                    def.id(),
                                                    error);
                                        hold.complete(null);
                                    });
        } catch (RuntimeException ex) {
            engine.log.error("퀘스트 보상 처리 실패: {} {}", player.getUniqueId(), def.id(), ex);
            hold.complete(null);
        }
    }

    /**
     * Completion (steps 1~5).
     *
     * @param reward if false, completes without rewards (admin command --no-reward)
     */
    CompletableFuture<Boolean> complete(Player player, QuestDef def, boolean reward) {
        TurnIn turnIn = prepare(player, def, reward);
        if (turnIn == null) return CompletableFuture.completedFuture(false);
        var _ =
                engine.serial(player.getUniqueId(), turnIn.write)
                        .whenCompleteAsync(turnIn.finish, engine.tasks.main());
        return turnIn.done;
    }

    /** A normal turn-in owns its transaction. An exam joins the job payment instead. */
    private static final class TurnIn implements JobAdvanceCheckEvent.Submission {
        private final CompletableFuture<Boolean> done;
        private final SqlFunction<Runnable> write;
        private final BiConsumer<@Nullable Runnable, @Nullable Throwable> finish;
        private @Nullable Runnable afterCommit;

        private TurnIn(
                CompletableFuture<Boolean> done,
                SqlFunction<Runnable> write,
                BiConsumer<@Nullable Runnable, @Nullable Throwable> finish) {
            this.done = done;
            this.write = write;
            this.finish = finish;
        }

        @Override
        public void write(Connection connection) throws SQLException {
            afterCommit = write.apply(connection);
        }

        @Override
        public void settle(boolean committed) {
            finish.accept(afterCommit, committed ? null : new SQLException("전직 결제가 취소되었습니다"));
        }
    }

    private @Nullable TurnIn prepare(Player player, QuestDef def, boolean reward) {
        HarborPlayer hp = engine.api.players().get(player);
        UUID uuid = hp.uuid();
        QuestId quest = def.id();
        QuestEntry entry = hp.get(QuestEngine.COMPONENT).entries().get(quest);
        if (entry == null
                || !entry.state().open()
                || !current(player, hp)
                || completing(uuid, quest)
                || settling.containsKey(key(uuid, quest))
                || (def.type().board() && !entry.current(engine.cycleOf(def)))) {
            return null;
        }
        // step 1: recheck and remove deliver items
        DeliverPlan.Result plan = deliverCheck.plan(player, def);
        if (!plan.ok() && reward) {
            deliverCheck.explainMissing(player, def, plan);
            return null;
        }
        List<ItemStack> removed = new ArrayList<>();
        List<UUID> uniques = new ArrayList<>();
        if (plan.ok()) {
            PlayerInventory inv = player.getInventory();
            for (Map.Entry<Integer, Integer> take : plan.take().entrySet()) {
                ItemStack stack = inv.getItem(take.getKey());
                if (stack == null) {
                    continue;
                }
                ItemStack copy = stack.clone();
                copy.setAmount(take.getValue());
                removed.add(copy);
                engine.api
                        .items()
                        .read(stack)
                        .ifPresent(
                                item -> {
                                    if (item instanceof HarborItem.Fish fish
                                            && fish.uid() != null) {
                                        uniques.add(fish.uid());
                                    }
                                });
                int left = stack.getAmount() - take.getValue();
                if (left <= 0) {
                    inv.setItem(take.getKey(), null);
                } else {
                    stack.setAmount(left);
                }
            }
        }
        AquariumDelivery.Batch batch;
        if (def.donateDelivered() && !removed.isEmpty()) {
            try {
                if (!(engine.deps.aquarium() instanceof AquariumDelivery aquarium))
                    throw new IllegalStateException("Aquarium delivery support unavailable");
                batch = aquarium.prepareDelivery(player, removed);
            } catch (RuntimeException ex) {
                engine.log.warn("수족관 납품 준비 실패: {}", quest, ex);
                var _ = delivery.giveBack(uuid, removed);
                engine.api.messages().send(player, "quest.error.complete_failed");
                return null;
            }
        } else {
            batch =
                    c -> {
                        for (UUID uid : uniques) {
                            if (!FishLedger.transition(
                                    c, uid, FishLedger.State.ACTIVE, FishLedger.State.DESTROYED)) {
                                throw new java.sql.SQLException(
                                        "Inactive fish ledger entry in delivery");
                            }
                        }
                        return () -> {};
                    };
        }
        RewardItems items;
        RewardItems.Plan parcel;
        try {
            items = reward ? new RewardItems(engine, player, def, entry) : null;
            Progress reserved = entry.progress().withPaid(Progress.PAID_GRANT);
            parcel =
                    items == null
                            ? new RewardItems.Plan(
                                    reserved.withPaid(Progress.PAID_DONE), List.of(), List.of())
                            : items.pack(player, reserved, false);
        } catch (RuntimeException error) {
            engine.log.warn("퀘스트 보상 준비 실패: {}", quest, error);
            var _ = delivery.giveBack(uuid, removed);
            engine.api.messages().send(player, "quest.error.complete_failed");
            return null;
        }
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        completing.add(key(uuid, quest));
        CompletableFuture<Void> sessionWrites = hold(uuid, quest);
        engine.invalidate(uuid);
        // Keep the queued last objective until it is durable. saveProgress only updates open
        // rows, so it cannot overwrite a successful completion, even on an immediate quit.
        Progress finished = parcel.progress();
        int rowSeason = entry.season();
        // Job payments supply their own transaction for the same completion and mail writes.
        return new TurnIn(
                done,
                c -> {
                    Runnable afterCommit = batch.record(c);
                    if (!QuestRepository.complete(c, uuid, rowSeason, quest, finished)) {
                        throw new java.sql.SQLException("이미 완료되었거나 진행 중이 아닌 퀘스트");
                    }
                    parcel.write(c);
                    return afterCommit;
                },
                (afterCommit, error) -> {
                    completing.remove(key(uuid, quest));
                    engine.invalidate(uuid);
                    if (error != null) {
                        engine.log.warn(
                                "퀘스트 완료 실패 {} {}: {}",
                                uuid,
                                quest,
                                String.valueOf(error.getMessage()));
                        var _ =
                                delivery.giveBack(uuid, removed)
                                        .whenComplete((v, ex) -> sessionWrites.complete(null));
                        if (player.isOnline()) {
                            engine.api.messages().send(player, "quest.error.complete_failed");
                        }
                        done.complete(false);
                        return;
                    }
                    QuestEntry completed =
                            new QuestEntry(quest, rowSeason, QuestState.COMPLETED, finished);
                    Optional<HarborPlayer> online = engine.api.players().get(uuid);
                    online.filter(
                                    p ->
                                            entry.equals(
                                                    p.get(QuestEngine.COMPONENT)
                                                            .entries()
                                                            .get(quest)))
                            .ifPresent(
                                    p ->
                                            engine.put(
                                                    p,
                                                    p.get(QuestEngine.COMPONENT).with(completed)));
                    Bukkit.getPluginManager()
                            .callEvent(
                                    new QuestStateChangedEvent(
                                            uuid, quest, entry.state(), QuestState.COMPLETED));
                    try {
                        afterCommit.run();
                    } catch (RuntimeException ex) {
                        // SQL already committed. Never return the fish or skip the
                        // quest reward here.
                        engine.log.error("수족관 납품 알림 실패: {}", quest, ex);
                    }
                    if (items != null) {
                        parcel.notifyPosted(engine, uuid);
                        settle(player, def, completed, items, sessionWrites);
                    } else {
                        var _ =
                                engine.setCompletionFlag(uuid, def)
                                        .whenComplete((v, ex) -> sessionWrites.complete(null));
                        effects.afterComplete(
                                uuid,
                                def,
                                completed,
                                effects.summary(def, finished.snap(), List.of()));
                    }
                    // The normal grant saves its own inventory. A forced completion
                    // may still have removed delivery items.
                    if (items == null && !removed.isEmpty()) engine.api.players().saveSoon(uuid);
                    done.complete(true);
                });
    }

    /** A slow completion can outlive the session hold timeout. A rejoin can still see READY. */
    void recover(Player player) {
        HarborPlayer hp = engine.api.players().get(player);
        for (QuestEntry entry : hp.get(QuestEngine.COMPONENT).entries().values()) {
            var id = key(hp.uuid(), entry.quest());
            var prior = settling.get(id);
            if (prior == null) {
                recover(player, hp, entry);
                continue;
            }
            // Wait for the old session to record what it actually handed out. Do not use this
            // join's stale snapshot or send its remaining items to a later connection.
            var _ =
                    prior.thenRunAsync(
                            () -> {
                                settling.remove(id, prior);
                                if (!current(player, hp) || settling.containsKey(id)) return;
                                hp.get(QuestEngine.COMPONENT)
                                        .entry(entry.quest())
                                        .ifPresent(latest -> recover(player, hp, latest));
                            },
                            engine.tasks.main());
        }
    }

    private void recover(Player player, HarborPlayer hp, QuestEntry entry) {
        if (entry.state() == QuestState.READY) {
            // A prior payment never authorizes taking the current inventory on login.
            engine.def(entry.quest())
                    .filter(engine::runsHere)
                    .map(d -> d.rewards().jobAdvance())
                    .filter(t -> t > 0 && t <= hp.jobTier().level())
                    .ifPresent(t -> engine.api.messages().send(player, "quest.job.paid_report"));
        }
        if (entry.state() != QuestState.COMPLETED || entry.progress().paid(Progress.PAID_DONE))
            return;
        engine.def(entry.quest())
                .filter(engine::runsHere)
                .ifPresent(
                        def -> {
                            engine.log.info("미지급 보상 복구: {} {}", player.getName(), def.id());
                            settle(player, def, entry, null, hold(hp.uuid(), def.id()));
                        });
    }

    // ------------------------------------------------------------------ deliver

    DeliverPlan.Result plan(Player player, QuestDef def) {
        return deliverCheck.plan(player, def);
    }
}
