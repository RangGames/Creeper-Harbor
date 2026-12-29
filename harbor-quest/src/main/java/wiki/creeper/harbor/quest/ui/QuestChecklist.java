package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;

/** One read-only projection for the list, the reader and the NPC's hand-in screen. */
record QuestChecklist(QuestState state, List<Step> steps, int done) {
    record Step(int number, Objective objective, int value, boolean current) {
        boolean done() {
            return remaining() == 0;
        }

        int remaining() {
            return objective.count() - value;
        }

        String unit() {
            return switch (objective.type()) {
                case "catch", "donate", "release", "red_crab" -> "fish";
                case "deliver" -> {
                    var target = objective.target();
                    if (target.isId("item")) {
                        var id = target.id();
                        yield id != null && id.hasPrefix("item/food/") ? "dish" : "item";
                    }
                    yield target.kind() == Target.Kind.ANY ? "item" : "fish";
                }
                case "cook", "eat" -> "dish";
                case "craft" -> "item";
                case "collection", "chart_percent" -> "percent";
                case "job_level" -> "level";
                case "job_tier" -> "tier";
                case "reputation", "affinity" -> "rank";
                default -> "times";
            };
        }
    }

    static QuestChecklist of(
            QuestDef def,
            QuestState state,
            Optional<Progress> progress,
            Map<String, Integer> visible) {
        return of(def, state, progress, visible, false);
    }

    static QuestChecklist of(
            QuestDef def,
            QuestState state,
            Optional<Progress> progress,
            Map<String, Integer> visible,
            boolean skipPromise) {
        boolean archive = state == QuestState.COMPLETED;
        boolean preview = state == QuestState.AVAILABLE;
        var active = progress.map(p -> QuestMachine.current(def, p)).orElse(List.of());
        List<Step> steps = new ArrayList<>();
        int done = 0;
        for (Objective o : def.objectives()) {
            if (preview && skipPromise && o.key().equals("promise")) continue;
            int value =
                    archive
                            ? o.count()
                            : Math.clamp(visible.getOrDefault(o.key(), 0), 0, o.count());
            // A future sequence gauge is not a completed step until the engine reaches it.
            if (!archive
                    && o.tracked()
                    && def.mode() == ObjectiveMode.SEQUENCE
                    && progress.isPresent()
                    && steps.size() > progress.get().index()) {
                value = Math.clamp(progress.get().count(o.key()), 0, o.count());
            }
            if (value == o.count()) done++;
            boolean current =
                    state.open()
                            && state != QuestState.COMPLETING
                            && value < o.count()
                            && (active.contains(o)
                                    || (!o.tracked()
                                            && (active.isEmpty()
                                                    || def.mode() == ObjectiveMode.ALL)));
            steps.add(new Step(steps.size() + 1, o, value, current));
        }
        // READY in storage deliberately excludes delivery. Never offer a report with missing stock.
        QuestState shown =
                state == QuestState.READY && done < steps.size() ? QuestState.ACTIVE : state;
        return new QuestChecklist(shown, List.copyOf(steps), preview ? 0 : done);
    }

    Optional<Step> focus() {
        if (state == QuestState.AVAILABLE) return steps.stream().findFirst();
        return steps.stream().filter(Step::current).findFirst();
    }

    boolean canReportHere(QuestDef def) {
        return state == QuestState.READY && def.turnInNpc().isEmpty();
    }

    static boolean automatic(QuestDef def) {
        return def.turnInNpc().isEmpty()
                && def.rewards().jobAdvance() == 0
                && def.objectives().stream().allMatch(Objective::tracked);
    }
}
