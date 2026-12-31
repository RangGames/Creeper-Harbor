package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.content.JobsContent;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;

class JobProgressionTest {
    private static JobsBalance balance;
    private static Map<SkillId, SkillNode> nodes;
    private static Map<JobLine, JobLineDef> lines;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        JobsContent.TYPES.forEach(loader::register);
        loader.addCheck(Balance.TYPE, JobsContent.CURVE_CHECK);
        loader.addCheck(JobLineDef.TYPE, JobsContent.CAPSTONE_CHECK);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        balance = new JobsBalance(snapshot.single(Balance.TYPE));
        nodes =
                snapshot.all(SkillNode.TYPE).values().stream()
                        .collect(Collectors.toMap(SkillNode::id, n -> n));
        lines =
                snapshot.all(JobLineDef.TYPE).values().stream()
                        .collect(Collectors.toMap(JobLineDef::line, n -> n));
    }

    @Test
    void guideIsOnlyShownOnTheFirstLevelGrant() {
        assertTrue(JobProgression.firstGuide(1, false));
        assertFalse(JobProgression.firstGuide(1, true));
        assertFalse(JobProgression.firstGuide(4, false));
    }

    @Test
    void overflowCarriesOnlyOneLevelAtEachPromotion() {
        LevelCurve curve = LevelCurve.of(balance);
        assertEquals(2, JobProgression.advance(curve, 1, 0, 0, 1, 30).level());
        for (var tier : JobTier.values()) {
            int cap = balance.levelCap(tier);
            var reached = JobProgression.advance(curve, cap - 1, 1, 0, Long.MAX_VALUE, cap);
            assertEquals(new JobProgression.Progress(cap, 0, curve.need(cap)), reached);
            assertEquals(
                    reached, JobProgression.advance(curve, cap, 0, reached.overflow(), 10, cap));
            assertEquals(tier.level() + 2, balance.qualityCap(tier));
            if (tier == JobTier.THIRD) continue;
            var next = JobTier.of(tier.level() + 1);
            assertEquals(cap, balance.advanceLevel(next));
            assertEquals(
                    new JobProgression.Progress(cap + 1, 0, 0),
                    JobProgression.advance(
                            curve, cap, 0, 0, reached.overflow(), balance.levelCap(next)));
        }
    }

    @Test
    void everyShippedSkillIsReachableAndCapped() {
        assertEquals(4, lines.size());
        assertEquals(46, nodes.size());
        for (var line : JobLine.values()) {
            JobsData data = JobsData.EMPTY;
            var cap = lines.get(line).capstone();
            assertNotNull(cap);
            for (var n :
                    nodes.values().stream()
                            .filter(node -> node.line() == null || node.line() == line)
                            .sorted(
                                    Comparator.comparing(SkillNode::kind)
                                            .thenComparingInt(SkillNode::tier))
                            .toList()) {
                int tier =
                        switch (n.kind()) {
                            case COMMON -> 1;
                            case LINE_SECOND -> 2;
                            default -> 3;
                        };
                JobLine owner = tier == 1 ? null : line;
                if (tier > 1) assertFalse(SkillAllocator.allowed(n, tier - 1, line));
                if (n.kind() == SkillNode.Kind.CAPSTONE) {
                    assertEquals(cap.node(), n.id());
                    assertEquals(
                            InvestResult.JOB_LOCKED,
                            SkillAllocator.check(
                                    nodes, balance, JobsData.EMPTY, line, 3, 1000, n.id()));
                }
                assertEquals(
                        InvestResult.NOT_ENOUGH_MULBINEUL,
                        SkillAllocator.check(
                                nodes, balance, data, owner, tier, n.cost() - 1, n.id()),
                        n.name());
                for (int rank = 1; rank <= n.maxRank(); rank++) {
                    assertEquals(
                            InvestResult.OK,
                            SkillAllocator.check(
                                    nodes, balance, data, owner, tier, n.cost(), n.id()),
                            n.name());
                    data = data.invest(n.id(), n.cost());
                    assertEquals(rank, data.rank(n.id()));
                }
                assertEquals(
                        InvestResult.MAX_RANK,
                        SkillAllocator.check(nodes, balance, data, owner, tier, 1000, n.id()));
            }
        }
    }

    @Test
    void lineAndTierLocksAreIndependent() {
        SkillId common = SkillId.parse("skill/common/quick_hands");
        assertEquals(
                InvestResult.TIER_LOCKED,
                SkillAllocator.check(nodes, balance, JobsData.EMPTY, null, 1, 100, common));
        var other = SkillId.parse("skill/explore_2/tailwind");
        var foreign = JobsData.EMPTY.invest(SkillId.parse("skill/collect_2/condition_hint"), 34);
        assertEquals(
                InvestResult.JOB_LOCKED,
                SkillAllocator.check(nodes, balance, foreign, JobLine.PRODUCE, 2, 100, other));
        assertEquals(
                InvestResult.OK,
                SkillAllocator.check(nodes, balance, foreign, JobLine.PRODUCE, 3, 100, other));
        assertEquals(
                InvestResult.JOB_LOCKED,
                SkillAllocator.check(
                        nodes, balance, foreign.invest(other, 6), JobLine.PRODUCE, 3, 100, other));
        assertFalse(
                SkillAllocator.allowed(
                        nodes.get(SkillId.parse("skill/explore_3/chart_master")),
                        3,
                        JobLine.PRODUCE));
        assertFalse(
                SkillAllocator.allowed(
                        nodes.get(SkillId.parse("skill/capstone/deep_trap")), 3, JobLine.EXPLORE));
    }

    @Test
    void refundUsesAmountsPaidAndKeepsUnrelatedProgress() {
        var common = SkillId.parse("skill/common/casting");
        var line = SkillId.parse("skill/explore_2/tailwind");
        var data =
                JobsData.EMPTY
                        .invest(common, 3)
                        .invest(common, 4)
                        .invest(line, 6)
                        .withOverflow(17)
                        .withTierFirst(4);
        assertEquals(
                7, SkillAllocator.pointsIn(nodes, data, n -> n.kind() == SkillNode.Kind.COMMON));
        var after = data.withSkills(Map.of(line, 1)).withFreeResetUsed();
        assertEquals(Map.of(line, 6L), after.invested());
        assertEquals(17, after.overflowExp());
        assertTrue(after.tierFirstQ4());
        assertTrue(after.freeResetUsed());
        assertEquals(4, after.invest(common, 4).invested().get(common));
        assertEquals(
                8, JobsData.EMPTY.withRank(common, 1).invest(common, 4).invested().get(common));
    }

    @Test
    void personalAndWeeklyUsesDoNotConsumeEachOther() {
        var now = Instant.parse("2027-01-10T00:00:00Z");
        var weekly = lines.get(JobLine.ECONOMY).capstone();
        var active = lines.get(JobLine.COLLECT).capstone();
        var data = CapstoneService.nextUse(JobsData.EMPTY, now, 6, false, false);
        assertEquals(1, CapstoneService.weeklyLeft(data, weekly, 6));
        assertEquals(
                Duration.ofHours(23),
                CapstoneService.cooldownLeft(data, active, now.plusSeconds(3600)));
        assertEquals(
                Duration.ZERO, CapstoneService.cooldownLeft(data, active, now.plusSeconds(86400)));
        assertEquals(60, CapstoneService.minutes(Duration.ofHours(1)));
        assertEquals(1, CapstoneService.minutes(Duration.ofMillis(1)));
        var sold = CapstoneService.nextUse(data.withCapstoneCleared(), now, 6, true, false);
        assertEquals(0, CapstoneService.weeklyLeft(sold, weekly, 6));
        assertEquals(1, CapstoneService.weeklyLeft(sold, weekly, 7));
        assertEquals(0, CapstoneService.weeklyLeft(sold.withCapstoneCleared(), weekly, 6));
    }
}
