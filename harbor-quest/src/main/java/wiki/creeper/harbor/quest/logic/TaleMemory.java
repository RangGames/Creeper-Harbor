package wiki.creeper.harbor.quest.logic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Rewards.AffinityReward;
import wiki.creeper.harbor.quest.content.TaleBranch;

/** Proposed progress metadata. Zero means the player never answered, including legacy saves. */
public final class TaleMemory {
    static final String ANSWER = "@answer/";
    public static final String PRIOR = "@prior";

    private TaleMemory() {}

    public static int answer(Progress progress, String key) {
        int value = progress.count(ANSWER + key);
        return value == 1 || value == 2 ? value : 0;
    }

    /**
     * Commit the reply together with the successful objective step, never on opening the dialog.
     */
    public static Progress record(Progress advanced, String key, int choice) {
        if ((choice != 1 && choice != 2) || advanced.count(key) == 0 || answer(advanced, key) != 0)
            return advanced;
        Map<String, Integer> counts = new LinkedHashMap<>(advanced.counts());
        counts.put(ANSWER + key, choice);
        return advanced.withCounts(counts, advanced.index());
    }

    public static int ending(TaleBranch branch, Progress progress) {
        return answer(progress, branch.decisions().getLast().key());
    }

    public static List<AffinityReward> bonuses(TaleBranch branch, Progress progress) {
        return branch.decisions().stream()
                .filter(d -> answer(progress, d.key()) != 0 && progress.count(d.key()) > 0)
                .map(d -> answer(progress, d.key()) == 1 ? d.a() : d.b())
                .toList();
    }

    /**
     * Freeze the previous episode at acceptance. Legacy saves do not acquire an invented promise.
     */
    public static Progress start(QuestDef def, Progress fresh, int prior) {
        if (prior != 1 && prior != 2)
            return def.objective("promise").isPresent()
                    ? QuestMachine.force(def, fresh, "promise", 1)
                    : fresh;
        Map<String, Integer> counts = new LinkedHashMap<>(fresh.counts());
        counts.put(PRIOR, prior);
        return fresh.withCounts(counts, fresh.index());
    }

    public static int route(TaleBranch branch, String key, @Nullable Progress progress, int prior) {
        if (key.equals("promise")) return prior;
        if (key.equals("interlude") && progress != null)
            return answer(progress, branch.decisions().getFirst().key());
        return 0;
    }

    public static Objective action(TaleBranch branch, Objective base, int route) {
        if (route == 2)
            for (var variant : branch.variants())
                if (variant.key().equals(base.key())) return variant;
        return base;
    }
}
