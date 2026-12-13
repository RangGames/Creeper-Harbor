package wiki.creeper.harbor.quest.data;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A player's achievements (immutable). Counts survive seasons (proposed).
 *
 * @param progress achievement ID → counted value
 * @param done achievement IDs already achieved
 */
public record AchievementData(Map<String, Integer> progress, Set<String> done) {

    public static final AchievementData EMPTY = new AchievementData(Map.of(), Set.of());

    public AchievementData {
        progress = Map.copyOf(progress);
        done = Set.copyOf(done);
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
        return new AchievementData(next, done);
    }

    public AchievementData withDone(String id, int value) {
        Map<String, Integer> next = new HashMap<>(progress);
        next.put(id, value);
        Set<String> nextDone = new HashSet<>(done);
        nextDone.add(id);
        return new AchievementData(next, nextDone);
    }

    public AchievementData without(String id) {
        Map<String, Integer> next = new HashMap<>(progress);
        next.remove(id);
        Set<String> nextDone = new HashSet<>(done);
        nextDone.remove(id);
        return new AchievementData(next, nextDone);
    }
}
