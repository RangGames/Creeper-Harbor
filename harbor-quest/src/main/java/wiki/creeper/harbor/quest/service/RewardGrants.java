package wiki.creeper.harbor.quest.service;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.jobs.api.ExpGrant;
import wiki.creeper.harbor.jobs.api.ExpSource;
import wiki.creeper.harbor.npc.api.AffinitySource;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.data.QuestRepository;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.RefIds;
import wiki.creeper.harbor.season.api.TitleId;

/**
 * Reward payout steps 3~4 (docs 20 6.4): currency via the ledger reference ID unique key;
 * reputation, flags, titles and chronicle idempotently; experience, affinity, hints and items (the
 * grant bundle) are given after being recorded in the completion transaction. When everything is
 * done, done is recorded in paid. See {@link RewardPayer} for the order and recovery rules.
 */
final class RewardGrants {

    private final QuestEngine engine;

    RewardGrants(QuestEngine engine) {
        this.engine = engine;
    }

    /**
     * Fresh completions already own the grant reservation. On recovery only an unreserved row may
     * claim the non-repeatable bundle. The caller holds the session through the final write.
     */
    CompletableFuture<Void> pay(
            Player player, QuestDef def, QuestEntry entry, @Nullable RewardItems fresh) {
        UUID uuid = player.getUniqueId();
        String ref = RefIds.reward(def.id(), entry.season(), entry.progress().cycle());
        CompletableFuture<QuestEntry> grant;
        if (fresh != null) {
            grant = deliver(player, def, entry, fresh, ref);
        } else if (entry.progress().paid(Progress.PAID_GRANT)) {
            grant = CompletableFuture.completedFuture(entry);
        } else {
            RewardItems items = new RewardItems(engine, player, def, entry);
            RewardItems.Plan plan =
                    items.pack(player, entry.progress().withPaid(Progress.PAID_GRANT), false);
            grant =
                    store(uuid, entry, plan.progress(), plan)
                            .thenCompose(reserved -> deliver(player, def, reserved, items, ref));
        }
        List<CompletableFuture<Boolean>> idempotent = repeatable(uuid, def, entry, ref);
        if (fresh != null) {
            var _ =
                    grant.whenCompleteAsync(
                            (state, error) -> {
                                var effects = engine.payer().effects();
                                effects.afterComplete(
                                        uuid,
                                        def,
                                        entry,
                                        effects.summary(
                                                def, entry.progress().snap(), fresh.names()));
                            },
                            engine.tasks.main());
        }
        CompletableFuture<Void> other =
                CompletableFuture.allOf(idempotent.toArray(CompletableFuture[]::new));
        return CompletableFuture.allOf(grant, other)
                .thenComposeAsync(
                        v -> {
                            QuestEntry applied = grant.getNow(entry);
                            if (!applied.progress().paid(Progress.PAID_GRANT)) {
                                // This session ended before delivery. The next join will reserve
                                // the remainder.
                                return CompletableFuture.completedFuture(null);
                            }
                            if (idempotent.stream()
                                    .anyMatch(f -> !Boolean.TRUE.equals(f.getNow(false)))) {
                                engine.log.warn(
                                        "퀘스트 보상 일부를 주지 못했습니다 (다음 접속 때 다시 시도): {} {}",
                                        uuid,
                                        def.id());
                                return CompletableFuture.completedFuture(null);
                            }
                            return store(
                                            uuid,
                                            applied,
                                            applied.progress().withPaid(Progress.PAID_DONE),
                                            null)
                                    .thenApply(ignore -> null);
                        },
                        engine.tasks.main());
    }

    /** Only change the exact completed row that this callback reserved, in SQL and in memory. */
    private CompletableFuture<QuestEntry> store(
            UUID uuid, QuestEntry expected, Progress next, RewardItems.@Nullable Plan plan) {
        return engine.serial(
                        uuid,
                        c -> {
                            if (!QuestRepository.savePaid(c, uuid, expected, next))
                                throw new SQLException("Stale quest payout: " + expected.quest());
                            if (plan != null) plan.write(c);
                            return expected.withProgress(next);
                        })
                .thenApply(
                        saved -> {
                            engine.api
                                    .players()
                                    .get(uuid)
                                    .ifPresent(
                                            hp -> {
                                                var data = hp.get(QuestEngine.COMPONENT);
                                                if (expected.equals(
                                                        data.entries().get(expected.quest())))
                                                    hp.set(QuestEngine.COMPONENT, data.with(saved));
                                            });
                            if (plan != null) plan.notifyPosted(engine, uuid);
                            return saved;
                        });
    }

    /** The quit flush also retries a failed release. A newer payout makes that retry a no-op. */
    private CompletableFuture<QuestEntry> release(UUID uuid, QuestEntry entry) {
        var pending = entry.progress().releaseGrant();
        return store(uuid, entry, pending, null)
                .whenComplete(
                        (saved, error) -> {
                            if (error == null) return;
                            String key =
                                    QuestEngine.queueKey(uuid, entry.quest())
                                            + ":release:"
                                            + pending.acceptedAt();
                            engine.api
                                    .writeBehind()
                                    .enqueue(
                                            key,
                                            c -> QuestRepository.savePaid(c, uuid, entry, pending));
                        });
    }

    /**
     * No async gap between the final inventory check and insertion. A second disconnect during
     * recovery releases the reservation too. Already mailed quantities always stay recorded.
     */
    @SuppressWarnings("ReferenceEquality") // A reconnected player must recover in the new session.
    private CompletableFuture<QuestEntry> deliver(
            Player player, QuestDef def, QuestEntry entry, RewardItems items, String ref) {
        var uuid = player.getUniqueId();
        if (!player.isOnline()
                || Bukkit.getPlayer(uuid) != player
                || engine.api.players().get(uuid).isEmpty()
                || engine.api.players().frozen(uuid)) {
            return release(uuid, entry);
        }
        var plan = items.pack(player, entry.progress(), true);
        if (!plan.mail().isEmpty()) {
            // Another pickup occupied a slot during SQL. Nothing has been inserted yet.
            return store(uuid, entry, plan.progress(), plan)
                    .exceptionallyComposeAsync(
                            error -> {
                                engine.log.warn("추가 보상 우편 저장 실패: {} {}", uuid, def.id(), error);
                                return release(uuid, entry);
                            },
                            engine.tasks.main())
                    .thenCompose(
                            next ->
                                    next.progress().paid(Progress.PAID_GRANT)
                                            ? deliver(player, def, next, items, ref)
                                            : CompletableFuture.completedFuture(next));
        }
        grant(player, def, entry.progress(), ref);
        // Persist the exam's surrendered fish, tier and experience before marking rewards paid.
        if (def.main() || def.rewards().jobAdvance() > 0)
            return engine.api.players().saveNow(uuid).thenApply(v -> entry);
        engine.api.players().saveSoon(uuid);
        return CompletableFuture.completedFuture(entry);
    }

    private List<CompletableFuture<Boolean>> repeatable(
            UUID uuid, QuestDef def, QuestEntry entry, String ref) {
        Progress progress = entry.progress();
        Progress.Snapshot snap = progress.snap();
        Rewards rewards = def.rewards();
        List<CompletableFuture<Boolean>> idempotent = new ArrayList<>();
        // step 3: currency (ledger reference ID unique key)
        if (snap.gold() > 0) {
            idempotent.add(
                    engine.api
                            .currency()
                            .give(uuid, Currency.GOLD, snap.gold(), LedgerReason.QUEST_REWARD, ref)
                            .thenApply(r -> r.isOk() || isDuplicate(r)));
        }
        if (snap.mulbineul() > 0) {
            idempotent.add(
                    engine.api
                            .currency()
                            .give(
                                    uuid,
                                    Currency.MULBINEUL,
                                    snap.mulbineul(),
                                    LedgerReason.QUEST_REWARD,
                                    ref)
                            .thenApply(r -> r.isOk() || isDuplicate(r)));
        }
        // step 4: idempotent rewards (reputation refId, flags, titles, chronicle)
        if (snap.reputation() > 0) {
            idempotent.add(
                    engine.deps
                            .reputation()
                            .add(uuid, snap.reputation(), RewardPayer.source(def.type()), ref)
                            .thenApply(
                                    r ->
                                            r.ok()
                                                    || r.status()
                                                            == wiki.creeper.harbor.npc.api
                                                                    .ReputationResult.Status
                                                                    .DUPLICATE
                                                    || r.status()
                                                            == wiki.creeper.harbor.npc.api
                                                                    .ReputationResult.Status
                                                                    .CAPPED));
        }
        idempotent.add(engine.setCompletionFlag(uuid, def).thenApply(v -> true));
        for (Rewards.FlagReward f : rewards.flags()) {
            CompletableFuture<Void> set =
                    f.server()
                            ? engine.api.flags().setServer(f.flag(), "1", f.seasonal())
                            : engine.api
                                    .flags()
                                    .setPlayer(
                                            uuid,
                                            f.seasonal()
                                                    ? FlagService.Scope.SEASON
                                                    : FlagService.Scope.PERM,
                                            f.flag());
            idempotent.add(set.thenApply(v -> true));
        }
        String title = rewards.title();
        if (title != null) {
            idempotent.add(
                    engine.deps
                            .titles()
                            .grant(uuid, TitleId.of(title), RefIds.title(def.id()))
                            .thenApply(g -> g.owned()));
        }
        String piece = rewards.chronicle();
        if (piece != null) {
            idempotent.add(engine.chronicle().award(uuid, piece));
        }
        return idempotent;
    }

    private static boolean isDuplicate(Result<Long, LedgerError> r) {
        return r instanceof Result.Err<Long, LedgerError> err
                && err.error() == LedgerError.DUPLICATE;
    }

    /** Experience, affinity and hints (main thread, online). */
    private void grant(Player player, QuestDef def, Progress progress, String ref) {
        UUID uuid = player.getUniqueId();
        Rewards rewards = def.rewards();
        var snap = progress.snap();
        if (snap.exp() > 0) {
            engine.deps.jobs().grantExp(uuid, new ExpGrant(ExpSource.QUEST, snap.exp(), null, ref));
        }
        for (Rewards.AffinityReward a : rewards.affinity()) {
            engine.deps.affinity().add(uuid, a.npc(), a.value(), AffinitySource.QUEST);
        }
        TaleStories.grant(engine, player, def, progress);
        for (Rewards.HintReward h : rewards.hints()) {
            RegionId region =
                    h.region() != null ? h.region() : engine.highestRegion(uuid).orElse(null);
            for (int i = 0; i < h.count(); i++) {
                if (engine.deps.hints().grantRandom(uuid, region, "quest").isEmpty()) {
                    // substitute gold when there is no hint left to give (docs 20 4.4 grantRandom
                    // rule, proposed value)
                    long gold = engine.boardRules().hintFallbackGold();
                    if (gold > 0) {
                        var _ =
                                engine.api
                                        .currency()
                                        .give(
                                                uuid,
                                                Currency.GOLD,
                                                gold,
                                                LedgerReason.QUEST_REWARD,
                                                RefIds.fit(ref + ":h" + i));
                    }
                }
            }
        }
    }
}
