package wiki.creeper.harbor.quest.content;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;

/** Collections of distinct earned IDs. Repeating the same recipe or request cannot fill a set. */
public final class AchievementSets {
    private AchievementSets() {}

    public static Map<String, List<String>> groups(AchievementDef def) {
        Map<String, List<String>> result = new HashMap<>();
        for (Achievement a : def.achievements()) {
            Objective o = a.objective();
            var id = o.target().id();
            if (id == null && !o.type().equals("flag")) continue;
            String path = id == null ? o.target().raw() : id.path();
            String group =
                    switch (o.type()) {
                        case "cook" -> "menu";
                        case "craft" -> "tools";
                        case "quest", "network_quest" -> {
                            if (path.startsWith("quest/region/tale_") && a.tab().startsWith("sea_"))
                                yield "tales_" + a.tab().substring(4);
                            if (path.startsWith("quest/daily/")) yield "daily";
                            if (path.startsWith("quest/weekly/")) yield "weekly";
                            if (path.startsWith("quest/collect/")) yield "collect";
                            yield "";
                        }
                        case "flag" -> path.startsWith("chronicle/") ? "pieces" : "";
                        default -> "";
                    };
            if (!group.isEmpty()) result.computeIfAbsent(group, k -> new ArrayList<>()).add(a.id());
        }
        Map<String, List<String>> sets = new HashMap<>();
        for (Achievement a : def.achievements()) {
            var target = a.objective().target().id();
            if (a.objective().type().equals("set") && target != null)
                sets.put(a.id(), List.copyOf(result.getOrDefault(target.name(), List.of())));
        }
        return Map.copyOf(sets);
    }
}
