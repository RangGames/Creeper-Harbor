package wiki.creeper.harbor.jobs.content;

import java.util.List;
import wiki.creeper.harbor.common.content.ContentCheck;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.jobs.service.LevelCurve;

/**
 * Jobs content types and checks. Uses no server API, so harbor-tools (CI) checks with the same
 * code.
 */
public final class JobsContent {

    public static final List<ContentType<?>> TYPES = List.of(SkillNode.TYPE, JobLineDef.TYPE);

    private JobsContent() {}

    /**
     * Rejects the reload if the level curve differs from the '7. Balance design' 3.1 table
     * (jobs.curve_check).
     */
    public static final ContentCheck<Balance> CURVE_CHECK =
            (balance, check) -> {
                for (var track : wiki.creeper.harbor.jobs.api.Practice.values()) {
                    try {
                        Technique.read(balance, track);
                    } catch (IllegalArgumentException invalid) {
                        check.error(
                                "jobs.techniques." + track.key() + " · " + invalid.getMessage());
                    }
                }
                JobsBalance jobs = new JobsBalance(balance);
                LevelCurve curve = LevelCurve.of(jobs);
                for (int[] expected : jobs.curveChecks()) {
                    int level = expected[0];
                    if (level < 1 || curve.cumulative(level) != expected[1]) {
                        check.error(
                                "jobs.curve_check: Lv"
                                        + level
                                        + " 누적 EXP가 "
                                        + curve.cumulative(Math.max(1, level))
                                        + "인데 표는 "
                                        + expected[1]
                                        + "입니다");
                    }
                }
            };

    /** Whether line tree node lines and capstone definitions match each other. */
    public static final ContentCheck<JobLineDef> CAPSTONE_CHECK =
            (def, check) -> {
                JobLineDef.Capstone capstone = def.capstone();
                if (capstone == null) {
                    return;
                }
                if ((capstone.item() != null) != (capstone.cooldownSeconds() > 0)
                        || (capstone.item() != null
                                && (capstone.durationSeconds() < 1
                                        || capstone.durationSeconds() > capstone.cooldownSeconds()
                                        || capstone.weeklyUses() > 0))) {
                    check.error("사용형 궁극기의 아이템, 지속 시간, 재사용 시간과 주간 제한을 확인하세요: " + capstone.node());
                }
                check.snapshot()
                        .get(SkillNode.TYPE, capstone.node().id())
                        .ifPresent(
                                node -> {
                                    if (node.cooldown() != capstone.cooldownSeconds()) {
                                        check.error("궁극기의 재사용 시간이 스킬 트리와 다릅니다: " + capstone.node());
                                    }
                                    if (node.kind() != SkillNode.Kind.CAPSTONE
                                            || node.line() != def.line()) {
                                        check.error(
                                                "capstone.node '"
                                                        + capstone.node()
                                                        + "'는 "
                                                        + def.line().key()
                                                        + " 계열의 캡스톤 노드가 아닙니다");
                                    }
                                });
            };
}
