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
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.FlagService;

/**
 * Clear rewards, per member, in one transaction: dungeon_member.rewarded 0 → 1, items and ruin fish
 * as a boss pending reward (kind dungeon, delivered by the same pipeline as boss loot: inventory or
 * /보스 보상), the season record, and gold through the ledger (DUNGEON_REWARD, reference
 * dungeon:&lt;run&gt;). A retry never pays twice: the rewarded flag and the ledger reference both
 * block it. The clear is also kept as the permanent flag dungeon_clear/&lt;name&gt;.
 */
final class DungeonRewards {

    static final String KIND = "dungeon";

    private final DungeonManager mgr;

    DungeonRewards(DungeonManager mgr) {
        this.mgr = mgr;
    }

    void grant(DungeonRun run, long durationMs) {
        int season = mgr.season();
        DungeonDef def = run.def;
        String flag = FlagService.requireName("dungeon_clear/" + def.id().name());
        // Affixes of the day and bonus rooms raise gold and the ruin fish chances (up to double)
        double mult =
                wiki.creeper.harbor.boss.logic.DungeonPlan.rewardMultiplier(run.affixes, run.bonus);
        for (DungeonRun.Member m : run.members.values()) {
            UUID uuid = m.uuid;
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
            UUID runId = run.id;
            String dungeon = def.id().name();
            SqlConsumer extra =
                    c -> {
                        if (!DungeonRepository.markRewarded(c, runId, uuid)) {
                            throw new LedgerException(LedgerError.REJECTED, "already rewarded");
                        }
                        if (!entries.isEmpty()) {
                            wiki.creeper.harbor.boss.data.BossRepository.insertPendingIgnore(
                                    c, pending);
                        }
                        DungeonRepository.recordClear(c, dungeon, uuid, season, durationMs);
                    };
            CompletableFuture<Boolean> done;
            if (gold > 0) {
                LedgerEntry entry =
                        new LedgerEntry(
                                uuid,
                                Currency.GOLD,
                                gold,
                                LedgerReason.DUNGEON_REWARD,
                                "dungeon:" + run.id);
                done =
                        mgr.api
                                .currency()
                                .atomic(List.of(entry), extra)
                                .thenApply(
                                        r -> {
                                            if (!r.isOk()) {
                                                mgr.log.warn(
                                                        "던전 보상 지급 실패 {} {}: {}", runId, uuid, r);
                                            }
                                            return r.isOk();
                                        });
            } else {
                done = mgr.api.database().asyncVoid(extra).thenApply(v -> true);
            }
            var _ =
                    done.thenAcceptAsync(
                                    ok -> {
                                        if (!ok) {
                                            return;
                                        }
                                        var _ =
                                                mgr.api
                                                        .flags()
                                                        .setPlayer(
                                                                uuid, FlagService.Scope.PERM, flag);
                                        Player p = Bukkit.getPlayer(uuid);
                                        if (p == null) {
                                            return;
                                        }
                                        mgr.api
                                                .messages()
                                                .send(
                                                        p,
                                                        "dungeon.reward.summary",
                                                        Placeholder.unparsed(
                                                                "gold", String.valueOf(gold)),
                                                        Placeholder.unparsed(
                                                                "count",
                                                                String.valueOf(entries.size())));
                                        if (!entries.isEmpty()) {
                                            mgr.encounters.rewards().deliverPending(p, false);
                                        }
                                    },
                                    mgr.tasks.main())
                            .exceptionally(
                                    e -> {
                                        mgr.log.warn(
                                                "던전 보상 처리 실패 {} {}: {}",
                                                runId,
                                                uuid,
                                                String.valueOf(e.getMessage()));
                                        return null;
                                    });
        }
    }

    /** Season best times (for /던전 기록). */
    CompletableFuture<List<DungeonRepository.Best>> top(DungeonDef def, int limit) {
        int season = mgr.season();
        String dungeon = def.id().name();
        return mgr.api.database().async(c -> DungeonRepository.top(c, dungeon, season, limit));
    }
}
