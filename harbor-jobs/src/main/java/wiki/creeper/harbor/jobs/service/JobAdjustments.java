package wiki.creeper.harbor.jobs.service;

import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.jobs.service.JobProgression.Progress;

/** Exact administrative edits. Only additive EXP runs the normal level reward path. */
public final class JobAdjustments {
    private JobAdjustments() {}

    public enum Operation {
        SET,
        ADD,
        REMOVE,
        RESET
    }

    public static void apply(
            JobsManager jobs, HarborPlayer hp, boolean level, Operation op, long amount) {
        if (!level && op == Operation.ADD) {
            jobs.addExp(hp, amount);
            return;
        }
        var data = jobs.data(hp);
        var before = new Progress(hp.level(), hp.exp(), data.overflowExp());
        var next = edit(jobs.curve(), jobs.levelCap(hp.jobTier()), before, level, op, amount);
        if (next.equals(before)) return;
        hp.setJob(hp.jobLine().orElse(null), hp.jobTier(), next.level(), next.exp());
        hp.set(JobsManager.COMPONENT, data.withOverflow(next.overflow()));
        jobs.updateCatchup(hp.uuid());
    }

    static Progress edit(
            LevelCurve curve, int cap, Progress old, boolean level, Operation op, long amount) {
        int lv = old.level();
        if (level) {
            int target =
                    switch (op) {
                        case SET -> Math.clamp(amount, 1, curve.maxLevel());
                        case ADD -> lv + (int) Math.min(amount, curve.maxLevel() - lv);
                        case REMOVE -> lv - (int) Math.min(amount, lv - 1);
                        case RESET -> 1;
                    };
            if (target == lv && (op == Operation.ADD || op == Operation.REMOVE)) return old;
            return new Progress(target, 0, 0);
        }
        return switch (op) {
            case RESET -> new Progress(lv, 0, 0);
            case REMOVE -> {
                long stored = Math.min(old.overflow(), amount);
                yield new Progress(
                        lv, Math.max(0, old.exp() - (amount - stored)), old.overflow() - stored);
            }
            case SET ->
                    lv >= cap
                            ? new Progress(lv, 0, Math.min(amount, curve.need(lv)))
                            : new Progress(
                                    lv, Math.min(amount, Math.max(0, curve.need(lv) - 1)), 0);
            case ADD -> throw new IllegalStateException("Use the normal reward path");
        };
    }
}
