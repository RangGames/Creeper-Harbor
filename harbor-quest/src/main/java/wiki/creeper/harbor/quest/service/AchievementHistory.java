package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;
import wiki.creeper.harbor.quest.data.AchievementData;

/** Reconcile only verifiable facts. Never replay quest rewards, catches or announcements. */
final class AchievementHistory {
    private final AchievementIndex index;
    private final AchievementData previous;
    private final Map<String, Integer> earned = new HashMap<>();
    private final Map<String, Integer> counts = new HashMap<>();

    AchievementHistory(AchievementIndex index, AchievementData previous) {
        this.index = index;
        this.previous = previous;
    }

    void restore(QuestEngine engine, HarborPlayer hp, AchievementManager manager) {
        var uuid = hp.uuid();
        var quests = new HashSet<>(previous.history());
        hp.get(QuestEngine.COMPONENT)
                .entries()
                .forEach(
                        (id, entry) -> {
                            if (entry.state() == QuestState.COMPLETED) quests.add(id.id());
                        });
        quests(quests);
        if (engine.plugin.getServer().getPluginManager().isPluginEnabled("Harbor-World")) {
            charts(wiki.creeper.harbor.quest.bridge.AchievementCharts.percentages(uuid));
            wiki.creeper.harbor.quest.bridge.AchievementCharts.treasure(uuid, this::treasure);
        }
        for (var a : index.of("visit")) {
            var region = a.objective().target().id();
            if (region != null && engine.api.flags().hasPlayer(uuid, "visited/" + region.name()))
                mark(a);
        }
        for (var pair : index.fish.entrySet()) {
            if (!previous.isDone(pair.getValue().id())
                    && engine.deps
                            .collection()
                            .isRegistered(uuid, new FishId(pair.getKey()), CollectionScope.TOTAL))
                mark(pair.getValue());
        }
        engine.deps
                .jobs()
                .skills(uuid)
                .forEach(
                        (skill, rank) -> {
                            if (rank > 0) mark(index.skills.get(skill.id()));
                        });
        for (var a : index.gauges) {
            if (!previous.isDone(a.id())
                    && manager.gaugeValue(hp, a.objective()) >= a.objective().count()) mark(a);
        }
    }

    void treasure(int digs, int barrels) {
        // Current-season receipts can prove missing progress but never replace a higher lifetime
        // count.
        for (var a : index.of("practice")) {
            if ("treasure".equals(a.objective().target().raw())) atLeast(a, digs);
        }
        for (var a : index.activities.getOrDefault("activity/flotsam", List.of())) {
            atLeast(a, barrels);
        }
    }

    void charts(Map<HarborId, Integer> charts) {
        int best = charts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        for (var a : index.of("chart_percent")) {
            var region = a.objective().target().id();
            atLeast(a, region == null ? best : charts.getOrDefault(region, 0));
        }
    }

    void quests(Set<HarborId> quests) {
        int boards = 0;
        for (var quest : quests) {
            mark(index.quests.get(quest));
            String path = quest.path();
            if (path.startsWith("quest/daily/")
                    || path.startsWith("quest/weekly/")
                    || path.startsWith("quest/collect/")) boards++;
        }
        // Repeated commissions can replace their old row. Distinct clears are a lower bound.
        for (var a : index.questTotals) atLeast(a, quests.size());
        for (var a : index.of("board")) atLeast(a, boards);
    }

    void mark(@Nullable Achievement a) {
        if (a != null && !previous.isDone(a.id())) {
            earned.put(a.id(), a.objective().count());
            counts.remove(a.id());
        }
    }

    void atLeast(Achievement a, int value) {
        if (previous.isDone(a.id()) || earned.containsKey(a.id())) return;
        if (value >= a.objective().count()) mark(a);
        else if (value > previous.count(a.id())) counts.merge(a.id(), value, Math::max);
    }

    AchievementData finish() {
        Set<String> done = new HashSet<>(previous.done());
        done.addAll(earned.keySet());
        int bosses = 0;
        for (var a : index.of("flag")) {
            if (done.contains(a.id()) && a.objective().target().raw().startsWith("boss_clear/"))
                bosses++;
        }
        for (var a : index.of("boss")) {
            if (a.objective().target().kind() == wiki.creeper.harbor.quest.content.Target.Kind.ANY)
                atLeast(a, bosses);
        }
        // Older builds recorded parallel milestones independently. Use the largest proven
        // value, never a sum: one catch may have advanced several milestones.
        for (var family : index.thresholds) {
            int best = 0;
            for (var a : family) {
                best = Math.max(best, previous.count(a.id()));
                best = Math.max(best, counts.getOrDefault(a.id(), 0));
                if (done.contains(a.id()) || earned.containsKey(a.id()))
                    best = Math.max(best, a.objective().count());
            }
            if (best > 0) for (var a : family) atLeast(a, best);
        }
        done.addAll(earned.keySet());
        for (var a : index.of("set")) {
            if (index.distinct(a.id(), done) >= a.objective().count()) mark(a);
        }
        if (earned.isEmpty() && counts.isEmpty() && previous.history().isEmpty()) return previous;
        done.addAll(earned.keySet());
        Map<String, Integer> values = new HashMap<>(previous.progress());
        values.putAll(counts);
        values.putAll(earned);
        return new AchievementData(values, done);
    }

    Map<String, Integer> earned() {
        return Map.copyOf(earned);
    }

    Map<String, Integer> counts() {
        return Map.copyOf(counts);
    }
}
