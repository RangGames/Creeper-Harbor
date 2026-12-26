package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.quest.content.AchievementDef;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;
import wiki.creeper.harbor.quest.content.AchievementSets;
import wiki.creeper.harbor.quest.content.Objective;

/** Immutable, per-snapshot lookups shared by all players. No catalog scan on ordinary actions. */
final class AchievementIndex {
    private static final Set<String> GAUGES =
            Set.of(
                    "job_level",
                    "job_tier",
                    "reputation",
                    "affinity",
                    "collection",
                    "flag",
                    "title");
    final AchievementDef def;
    final Map<String, List<Achievement>> byType;
    final Map<String, List<String>> groups;
    final List<Achievement> gauges;
    final List<List<Achievement>> thresholds;
    final Map<HarborId, Achievement> quests = new HashMap<>();
    final Map<HarborId, Achievement> fish = new HashMap<>();
    final Map<HarborId, Achievement> skills = new HashMap<>();
    final Map<String, List<Achievement>> activities = new HashMap<>();
    final Map<String, Achievement> byId = new LinkedHashMap<>();
    final Map<String, List<Achievement>> related = new HashMap<>();
    final Map<String, List<Achievement>> byTab = new LinkedHashMap<>();
    final Map<String, String> tabs = new LinkedHashMap<>();
    final Map<String, String> names = new HashMap<>();
    final Map<String, String> descriptions = new HashMap<>();
    final Map<String, String> search = new HashMap<>();
    final List<Achievement> questTotals = new ArrayList<>();

    static AchievementIndex from(ContentSnapshot snapshot) {
        var raw =
                snapshot.typeNames().contains(AchievementDef.TYPE.name())
                        ? snapshot.single(AchievementDef.TYPE)
                        : new AchievementDef(List.of(), List.of());
        return new AchievementIndex(raw, snapshot.all(FishDef.TYPE).keySet());
    }

    AchievementIndex(AchievementDef raw, Set<HarborId> released) {
        var list = new ArrayList<Achievement>();
        var mm = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage();
        for (var tab : raw.tabs()) {
            byTab.put(tab.id(), new ArrayList<>());
            tabs.put(tab.id(), mm.stripTags(tab.title()));
        }
        for (var a : raw.achievements()) {
            var o = a.objective();
            var id = o.target().id();
            if (o.type().equals("species") && (id == null || !released.contains(id))) continue;
            if (o.type().equals("catch")
                    && id != null
                    && o.target().isId("fish")
                    && !released.contains(id)) continue;
            String title = mm.stripTags(a.title());
            String description = mm.stripTags(a.description());
            names.put(a.id(), title);
            descriptions.put(a.id(), description);
            search.put(
                    a.id(),
                    AchievementSearch.normalize(
                            title + "|" + description + "|" + tabs.getOrDefault(a.tab(), "")));
            list.add(a);
            byId.put(a.id(), a);
            byTab.computeIfAbsent(a.tab(), k -> new ArrayList<>()).add(a);
            switch (o.type()) {
                case "quest", "network_quest", "lobby_quest" -> {
                    if (id == null) questTotals.add(a);
                    else quests.put(id, a);
                }
                case "activity" -> {
                    if (id != null)
                        activities.computeIfAbsent(id.path(), k -> new ArrayList<>()).add(a);
                }
                case "species" -> {
                    if (id != null) fish.put(id, a);
                }
                case "skill" -> {
                    if (id != null) skills.put(id, a);
                }
                default -> {}
            }
        }
        def = new AchievementDef(raw.tabs(), list);
        byType = def.byType();
        gauges = list.stream().filter(a -> GAUGES.contains(a.objective().type())).toList();
        groups = AchievementSets.groups(def);
        // Match all conditions, including catch source, size, quality, region and scope.
        // The key, label, waypoint and threshold have no effect on what increments a counter.
        Map<Objective, List<Achievement>> counters = new HashMap<>();
        for (var a : list) {
            var o = a.objective();
            if (GAUGES.contains(o.type()) || o.type().equals("set")) continue;
            if (o.count() == 1
                    && (o.type().equals("skill")
                            || o.type().equals("species")
                            || o.type().equals("network_quest")
                            || o.type().equals("lobby_quest"))) continue;
            var condition =
                    new Objective(
                            "condition",
                            o.type(),
                            o.target(),
                            1,
                            o.qualityMin(),
                            o.sizeMin(),
                            o.region(),
                            o.npc(),
                            o.source(),
                            null,
                            null,
                            o.scope(),
                            o.node(),
                            o.server());
            counters.computeIfAbsent(condition, k -> new ArrayList<>()).add(a);
        }
        thresholds =
                counters.values().stream().filter(v -> v.size() > 1).map(List::copyOf).toList();
        for (var a : of("set")) {
            for (String member : groups.getOrDefault(a.id(), List.of()))
                related.computeIfAbsent(member, k -> new ArrayList<>()).add(a);
        }
    }

    List<Achievement> of(String type) {
        return byType.getOrDefault(type, List.of());
    }

    String parent(Achievement a) {
        var parent = a.parent();
        return parent != null && byId.containsKey(parent)
                ? AdvancementJson.path(parent)
                : AdvancementJson.rootPath(a.tab());
    }

    int distinct(String set, Set<String> done) {
        int value = 0;
        for (String member : groups.getOrDefault(set, List.of()))
            if (done.contains(member)) value++;
        return value;
    }
}
