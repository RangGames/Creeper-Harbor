package wiki.creeper.harbor.quest.logic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestDef;

/**
 * Quest state machine and objective progress computation (docs 20 6.4). Pure computation only (no
 * server API or I/O).
 *
 * <pre>
 * LOCKED ⇄ AVAILABLE → ACTIVE → READY → COMPLETING → COMPLETED (repeatable: AVAILABLE in the next cycle)
 *                         ↘ ABANDONED(row deleted) · FAILED(event period ended)        ↘ READY on failure
 * </pre>
 */
public final class QuestMachine {

    private QuestMachine() {}

    /** Progress result. */
    public record Step(Progress progress, boolean changed, List<String> completedKeys) {}

    /**
     * Objectives currently progressing (the single current objective for sequence, all unfilled
     * objectives for all). deliver is excluded since it is checked on turn-in.
     */
    public static List<Objective> current(QuestDef quest, Progress progress) {
        List<Objective> result = new ArrayList<>();
        List<Objective> objectives = quest.objectives();
        if (quest.mode() == ObjectiveMode.SEQUENCE) {
            int i = progress.index();
            if (i >= 0 && i < objectives.size()) {
                Objective o = objectives.get(i);
                if (o.tracked() && progress.count(o.key()) < o.count()) {
                    result.add(o);
                }
            }
            return result;
        }
        for (Objective o : objectives) {
            if (o.tracked() && progress.count(o.key()) < o.count()) {
                result.add(o);
            }
        }
        return result;
    }

    /** Project live values for display only. Turn-in always recomputes the inventory plan. */
    public static int visibleCount(
            Objective o, int stored, int gauge, Map<String, Integer> missing) {
        if (!o.tracked()) return o.count() - missing.getOrDefault(o.key(), 0);
        return Math.clamp(Math.max(stored, gauge), 0, o.count());
    }

    /** Whether all tracked objectives are filled (excluding deliver). */
    public static boolean ready(QuestDef quest, Progress progress) {
        for (Objective o : quest.objectives()) {
            if (o.tracked() && progress.count(o.key()) < o.count()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Advances the objective by amount. Nothing changes if it is not a currently progressing
     * objective (protects sequence order). Never exceeds the objective count.
     */
    public static Step add(QuestDef quest, Progress progress, String key, int amount) {
        if (amount <= 0) {
            return new Step(progress, false, List.of());
        }
        Objective target = activeObjective(quest, progress, key);
        if (target == null) {
            return new Step(progress, false, List.of());
        }
        int before = progress.count(key);
        int after = (int) Math.min((long) target.count(), (long) before + amount);
        return apply(quest, progress, key, before, after, target);
    }

    /**
     * Gauge objective (reached value): overwritten with the current value. It never goes down (an
     * objective once filled stays filled).
     */
    public static Step set(QuestDef quest, Progress progress, String key, int value) {
        Objective target = activeObjective(quest, progress, key);
        if (target == null) {
            return new Step(progress, false, List.of());
        }
        int before = progress.count(key);
        int after = Math.min(target.count(), Math.max(before, value));
        return apply(quest, progress, key, before, after, target);
    }

    /** Admin command: sets the value as is (regardless of order). */
    public static Progress force(QuestDef quest, Progress progress, String key, int value) {
        Map<String, Integer> counts = new LinkedHashMap<>(progress.counts());
        quest.objective(key)
                .ifPresent(o -> counts.put(key, Math.max(0, Math.min(o.count(), value))));
        return progress.withCounts(counts, firstOpen(quest, counts));
    }

    private static Step apply(
            QuestDef quest,
            Progress progress,
            String key,
            int before,
            int after,
            Objective target) {
        if (after == before) {
            return new Step(progress, false, List.of());
        }
        Map<String, Integer> counts = new LinkedHashMap<>(progress.counts());
        counts.put(key, after);
        int index = quest.mode() == ObjectiveMode.SEQUENCE ? firstOpen(quest, counts) : 0;
        List<String> done = after >= target.count() ? List.of(key) : List.of();
        return new Step(progress.withCounts(counts, index), true, done);
    }

    private static @Nullable Objective activeObjective(
            QuestDef quest, Progress progress, String key) {
        for (Objective o : current(quest, progress)) {
            if (o.key().equals(key)) {
                return o;
            }
        }
        return null;
    }

    /**
     * sequence: index of the first unfilled tracked objective (the objective count if all are
     * filled).
     */
    static int firstOpen(QuestDef quest, Map<String, Integer> counts) {
        List<Objective> objectives = quest.objectives();
        for (int i = 0; i < objectives.size(); i++) {
            Objective o = objectives.get(i);
            if (o.tracked() && counts.getOrDefault(o.key(), 0) < o.count()) {
                return i;
            }
        }
        return objectives.size();
    }

    /**
     * Progress migration on reload (docs 20 6.4 edge cases): carries progress over by objective
     * key. Removed objectives are dropped, excess is trimmed when the count shrinks, and new
     * objectives start at 0.
     */
    public static Progress migrate(QuestDef quest, Progress progress) {
        return migrate(quest, progress, false);
    }

    /** Preserve earned main-story steps and regional reports across objective updates. */
    public static Progress migrate(QuestDef quest, Progress progress, boolean readyBeforeUpdate) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        boolean tale = quest.id().id().path().startsWith("quest/region/tale_");
        int prior = progress.count(TaleMemory.PRIOR);
        if (tale && (prior == 1 || prior == 2)) counts.put(TaleMemory.PRIOR, prior);
        for (int i = 0; i < quest.objectives().size(); i++) {
            Objective o = quest.objectives().get(i);
            int answer = TaleMemory.answer(progress, o.key());
            if (tale && o.type().equals("talk") && answer != 0 && progress.count(o.key()) > 0)
                counts.put(TaleMemory.ANSWER + o.key(), answer);
            for (var saved : progress.counts().entrySet()) {
                if (saved.getKey().equals("@landed/" + o.key())
                        || saved.getKey().startsWith("@bite/" + o.key() + "/"))
                    counts.put(saved.getKey(), saved.getValue());
            }
            int value = progress.count(o.key());
            // The main surveys grew by one. Keep a cleared step even after leaving its region,
            // but never round up a current step or change species-specific fishing progress.
            if (quest.main()
                    && quest.mode() == ObjectiveMode.SEQUENCE
                    && (readyBeforeUpdate || i < progress.index())
                    && value > 0
                    && value == o.count() - 1
                    && (o.type().equals("gather")
                            || (o.type().equals("catch") && !o.target().isId("fish")))) {
                value = o.count();
            }
            if (tale && o.key().equals("promise") && (readyBeforeUpdate || prior == 0))
                value = o.count();
            if (readyBeforeUpdate
                    && tale
                    && (o.key().equals("interlude") || o.key().equals("home"))) {
                value = o.count();
            }
            if (value > 0) {
                counts.put(o.key(), Math.min(value, o.count()));
            }
        }
        int index = quest.mode() == ObjectiveMode.SEQUENCE ? firstOpen(quest, counts) : 0;
        return progress.withCounts(counts, index).withVersion(quest.hash());
    }

    /**
     * State after progress: READY when all tracked objectives are filled, ACTIVE when a reload made
     * it unfilled again.
     */
    public static QuestState afterProgress(QuestState state, boolean ready) {
        if (state == QuestState.ACTIVE && ready) {
            return QuestState.READY;
        }
        if (state == QuestState.READY && !ready) {
            return QuestState.ACTIVE;
        }
        return state;
    }

    /**
     * Whether the state can be accepted (repeatable quests can accept again from COMPLETED once the
     * cycle changes).
     */
    public static boolean canAccept(QuestState state, boolean sameCycle) {
        return switch (state) {
            case LOCKED, ACTIVE, READY, COMPLETING, ORPHANED -> false;
            case AVAILABLE, ABANDONED -> true;
            case COMPLETED, FAILED -> !sameCycle;
        };
    }

    public static boolean canAbandon(QuestDef quest, QuestState state) {
        return quest.abandonable()
                && !quest.main()
                && (state == QuestState.ACTIVE || state == QuestState.READY);
    }

    public static boolean canTurnIn(QuestState state) {
        return state == QuestState.READY;
    }
}
