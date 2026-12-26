package wiki.creeper.harbor.quest.data;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * A player's achievements (immutable). Counts survive seasons.
 *
 * @param progress achievement ID → counted value
 * @param done achievement IDs already achieved
 * @param history completed quests from earlier seasons, consumed once on join
 */
public record AchievementData(
        Map<String, Integer> progress, Set<String> done, Set<HarborId> history) {

    public AchievementData(Map<String, Integer> progress, Set<String> done) {
        this(progress, done, Set.of());
    }

    public static final AchievementData EMPTY = new AchievementData(Map.of(), Set.of());

    public AchievementData {
        progress = Map.copyOf(progress);
        done = Set.copyOf(done);
        history = Set.copyOf(history);
    }

    public int count(String id) {
        return progress.getOrDefault(id, 0);
    }

    public boolean isDone(String id) {
        return done.contains(id);
    }

    public AchievementData withCount(String id, int value) {
        Map<String, Integer> next = new HashMap<>(progress);
        next.put(id, value);
        return new AchievementData(next, done, history);
    }

    public AchievementData withDone(String id, int value) {
        Map<String, Integer> next = new HashMap<>(progress);
        next.put(id, value);
        Set<String> nextDone = new HashSet<>(done);
        nextDone.add(id);
        return new AchievementData(next, nextDone, history);
    }

    public AchievementData without(String id) {
        Map<String, Integer> next = new HashMap<>(progress);
        next.remove(id);
        Set<String> nextDone = new HashSet<>(done);
        nextDone.remove(id);
        return new AchievementData(next, nextDone, history);
    }
}
