package wiki.creeper.harbor.jobs.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.api.event.SkillAllocatedEvent;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.data.JobsRepository;

/**
 * Skill investment (docs 20 2.4 SkillAllocator): the check order and the one-rank investment
 * transaction. Main thread only.
 */
final class SkillAllocator {

    private final JobsManager m;

    SkillAllocator(JobsManager m) {
        this.m = m;
    }

    static boolean allowed(
            SkillNode node, int tier, @org.jspecify.annotations.Nullable JobLine line) {
        return switch (node.kind()) {
            case COMMON -> true;
            case LINE_SECOND -> line != null && (tier >= 3 || (tier == 2 && node.line() == line));
            case LINE_THIRD, CAPSTONE -> tier >= 3 && line != null && node.line() == line;
        };
    }

    static long pointsIn(
            Map<SkillId, SkillNode> nodes,
            JobsData data,
            java.util.function.Predicate<SkillNode> filter) {
        long sum = 0;
        for (Map.Entry<SkillId, Integer> e : data.skills().entrySet()) {
            SkillNode node = nodes.get(e.getKey());
            if (node != null && filter.test(node)) {
                long paid = data.invested().getOrDefault(e.getKey(), 0L);
                sum += paid > 0 ? paid : node.invested(e.getValue());
            }
        }
        return sum;
    }

    /** Whether investment is possible (docs 20 2.4 check order). OK means it is. */
    InvestResult check(HarborPlayer hp, SkillId nodeId) {
        return check(
                m.nodes(),
                m.balance(),
                m.data(hp),
                hp.jobLine().orElse(null),
                hp.jobTier().level(),
                hp.balance(Currency.MULBINEUL),
                nodeId);
    }

    static InvestResult check(
            Map<SkillId, SkillNode> nodes,
            JobsBalance b,
            JobsData data,
            @org.jspecify.annotations.Nullable JobLine myLine,
            int tier,
            long available,
            SkillId nodeId) {
        SkillNode node = nodes.get(nodeId);
        if (node == null) return InvestResult.UNKNOWN_NODE;
        if (!allowed(node, tier, myLine)) return InvestResult.JOB_LOCKED;
        switch (node.kind()) {
            case COMMON -> {}
            case LINE_SECOND -> {
                if (node.line() != myLine) {
                    // Other lines' 2nd tier trees allow up to 40 total after the 3rd advancement
                    long other =
                            pointsIn(
                                    nodes,
                                    data,
                                    n ->
                                            n.kind() == SkillNode.Kind.LINE_SECOND
                                                    && n.line() != myLine);
                    if (other + node.cost() > b.otherLineLimit()) {
                        return InvestResult.JOB_LOCKED;
                    }
                }
            }
            case LINE_THIRD -> {}
            case CAPSTONE -> {
                long third =
                        pointsIn(
                                nodes,
                                data,
                                n -> n.kind() == SkillNode.Kind.LINE_THIRD && n.line() == myLine);
                if (third < b.capstoneRequires()) {
                    return InvestResult.JOB_LOCKED;
                }
            }
        }
        long inTree =
                pointsIn(nodes, data, n -> n.tree().equals(node.tree()) && n.line() == node.line());
        if (inTree < b.tierPoints(node.tier()) || inTree < node.pointsInTree()) {
            return InvestResult.TIER_LOCKED;
        }
        for (SkillId required : node.requiredNodes()) {
            if (data.rank(required) <= 0) {
                return InvestResult.REQUIRES_NODES;
            }
        }
        if (data.rank(nodeId) >= node.maxRank()) {
            return InvestResult.MAX_RANK;
        }
        if (available < node.cost()) {
            return InvestResult.NOT_ENOUGH_MULBINEUL;
        }
        return InvestResult.OK;
    }

    /**
     * Invests one rank. Mulbineul deduction (SKILL_INVEST) and the skill_alloc update (rank and
     * invested total) in one transaction.
     */
    CompletableFuture<InvestResult> invest(Player player, SkillId nodeId) {
        HarborPlayer hp = m.api().players().get(player);
        UUID uuid = hp.uuid();
        InvestResult result = check(hp, nodeId);
        if (result != InvestResult.OK) {
            return CompletableFuture.completedFuture(result);
        }
        if (m.api().players().frozen(uuid) || !m.busy().add(uuid)) {
            return CompletableFuture.completedFuture(InvestResult.BUSY);
        }
        SkillNode node = Objects.requireNonNull(m.nodes().get(nodeId));
        int rank = m.data(hp).rank(nodeId) + 1;
        long cost = node.cost();
        SeasonId season = hp.season();
        String ref = "inv:" + UUID.randomUUID();
        var operation =
                m.api()
                        .currency()
                        .atomic(
                                List.of(
                                        new LedgerEntry(
                                                uuid,
                                                Currency.MULBINEUL,
                                                -cost,
                                                LedgerReason.SKILL_INVEST,
                                                ref)),
                                c -> JobsRepository.setRank(c, uuid, season, nodeId, rank, cost))
                        .thenApply(
                                r -> {
                                    m.busy().remove(uuid);
                                    if (r
                                            instanceof
                                            Result.Err<List<Long>, LedgerError>(
                                                    LedgerError error)) {
                                        return error == LedgerError.INSUFFICIENT_FUNDS
                                                ? InvestResult.NOT_ENOUGH_MULBINEUL
                                                : InvestResult.FAILED;
                                    }
                                    if (!hp.equals(m.api().players().get(uuid).orElse(null)))
                                        return InvestResult.OK;
                                    hp.set(JobsManager.COMPONENT, m.data(hp).invest(nodeId, cost));
                                    m.rebuildModifiers(hp);
                                    Bukkit.getPluginManager()
                                            .callEvent(new SkillAllocatedEvent(uuid, nodeId, rank));
                                    return InvestResult.OK;
                                })
                        .exceptionallyAsync(
                                error -> {
                                    m.busy().remove(uuid);
                                    m.log().error("스킬 투자 실패: {}", uuid, error);
                                    return InvestResult.FAILED;
                                },
                                m.tasks().main());
        m.api().players().holdSession(uuid, operation);
        return operation;
    }
}
