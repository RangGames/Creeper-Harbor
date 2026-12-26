package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.boss.logic.LootRoller;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.core.api.FlagService;

/**
 * Clear rewards are rolled once and committed as a group. Pending items survive a full inventory.
 */
final class DungeonRewards {

    static final String KIND = "dungeon";

    private final DungeonManager mgr;

    DungeonRewards(DungeonManager mgr) {
        this.mgr = mgr;
    }

    void grant(DungeonRun run, long durationMs, List<UUID> members) {
        int season = mgr.season();
        DungeonDef def = run.def;
        var prizes = new ArrayList<DungeonPayout.Prize>();
        // Affixes of the day and bonus rooms raise gold and the ruin fish chances (up to double)
        double mult =
                wiki.creeper.harbor.boss.logic.DungeonPlan.rewardMultiplier(run.affixes, run.bonus);
        for (UUID uuid : members.stream().sorted().toList()) {
            SplittableRandom random = new SplittableRandom(LootRoller.seed(run.seed, uuid));
            long gold =
                    Math.round(
                            LootRoller.gold(def.loot().goldMin(), def.loot().goldMax(), random)
                                    * mult);
            List<PendingReward.Entry> entries = new ArrayList<>();
            for (LootRoller.Rolled r :
                    LootRoller.roll(def.loot().drops(), random, 0, Map.of(), 0).items()) {
                entries.add(new PendingReward.Entry("item", r.item().toString(), r.count(), null));
            }
            for (DungeonDef.FishDrop f : def.loot().fish()) {
                if (random.nextDouble() < Math.min(1, f.chance() * Math.min(2, mult))) {
                    entries.add(new PendingReward.Entry("fish", f.fish().toString(), 1, null));
                }
            }
            PendingReward pending =
                    new PendingReward(
                            PendingReward.idFor(run.id, uuid, KIND), run.id, uuid, KIND, entries);
            prizes.add(new DungeonPayout.Prize(pending, gold));
        }
        var payout = new DungeonPayout(run.id, def.id().name(), season, durationMs, prizes);
        var settlement =
                new DungeonSettlement(
                        () -> commit(payout),
                        () -> publish(payout),
                        err -> refund(payout, err),
                        mgr::later,
                        mgr.tasks.main());
        var completion = settlement.start();
        for (var prize : payout.prizes()) {
            mgr.api.players().holdSession(prize.pending().player(), completion);
        }
        var _ =
                completion.exceptionally(
                        error -> {
                            mgr.log.error("던전 정산 후속 처리 실패 {}", payout.run(), error);
                            return null;
                        });
    }

    private CompletableFuture<Boolean> commit(DungeonPayout payout) {
        var entries = payout.ledger();
        if (entries.isEmpty()) {
            return mgr.api.database().asyncVoid(payout::commit).thenApply(_ -> true);
        }
        return mgr.api
                .currency()
                .atomic(entries, payout::commit)
                .thenApply(
                        result -> {
                            if (result
                                    instanceof
                                    wiki.creeper.harbor.common.util.Result.Err<
                                            List<Long>, LedgerError>(var reason)) {
                                if (reason == LedgerError.DATABASE) {
                                    throw new IllegalStateException(
                                            "Dungeon reward transaction failed");
                                }
                                mgr.log.warn("던전 보상 중복 또는 거절 {} · {}", payout.run(), reason);
                                return false;
                            }
                            return true;
                        });
    }

    private CompletableFuture<Void> refund(DungeonPayout payout, Throwable error) {
        // If the database is still unavailable, startup recovery will abort the RUNNING row.
        mgr.log.error("던전 보상 저장 실패 · 입장 횟수 복구 요청 {}", payout.run(), error);
        return mgr.api
                .database()
                .async(c -> DungeonRepository.endRun(c, payout.run(), "ABORTED", 0))
                .thenAcceptAsync(
                        refunded -> {
                            if (!Boolean.TRUE.equals(refunded)) return;
                            for (var prize : payout.prizes()) {
                                Player p = Bukkit.getPlayer(prize.pending().player());
                                if (p != null) mgr.messages().send(p, "dungeon.end.error");
                            }
                        },
                        mgr.tasks.main());
    }

    private CompletableFuture<Void> publish(DungeonPayout payout) {
        List<CompletableFuture<Void>> updates = new ArrayList<>();
        String flag = payout.clearFlag();
        for (var prize : payout.prizes()) {
            UUID uuid = prize.pending().player();
            try {
                // The row is durable. Use Core's idempotent setter to refresh local and remote
                // caches and fire the ordinary flag change event, even during a handoff.
                updates.add(mgr.api.flags().setPlayer(uuid, FlagService.Scope.PERM, flag));
                announce(prize);
            } catch (RuntimeException error) {
                mgr.log.warn("던전 완료 알림 실패 {}", uuid, error);
            }
        }
        return CompletableFuture.allOf(updates.toArray(CompletableFuture[]::new));
    }

    private void announce(DungeonPayout.Prize prize) {
        UUID uuid = prize.pending().player();
        Player p = Bukkit.getPlayer(uuid);
        if (p == null || mgr.api.players().frozen(uuid)) return;
        mgr.messages()
                .send(
                        p,
                        "dungeon.reward.summary",
                        Placeholder.unparsed("gold", Long.toString(prize.gold())),
                        Placeholder.unparsed("count", Long.toString(prize.itemCount())));
        if (!prize.pending().entries().isEmpty()) mgr.encounters.rewards().deliverPending(p, false);
    }

    /** Season best times (for /던전 기록). */
    CompletableFuture<List<DungeonRepository.Best>> top(DungeonDef def, int limit) {
        int season = mgr.season();
        String dungeon = def.id().name();
        return mgr.api.database().async(c -> DungeonRepository.top(c, dungeon, season, limit));
    }
}
