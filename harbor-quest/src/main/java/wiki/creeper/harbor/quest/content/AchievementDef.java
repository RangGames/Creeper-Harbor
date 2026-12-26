package wiki.creeper.harbor.quest.content;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Server achievements (achievements.yml). Each achievement is one quest-style objective that counts
 * permanently (never reset by a season) and is shown as a custom advancement in the vanilla
 * advancement screen, one tab per {@link Tab}. The vanilla advancements are turned off in the
 * server config (paper-global.yml advancements.disabled).
 *
 * @param tabs advancement screen tabs, in order
 * @param achievements achievements, in order (a parent must come before its children)
 */
public record AchievementDef(List<Tab> tabs, List<Achievement> achievements) {

    /**
     * One advancement tab (its root advancement is granted to everyone on join).
     *
     * @param background texture shown behind the tab (e.g. minecraft:block/prismarine_bricks)
     */
    public record Tab(
            String id,
            String title,
            String description,
            String icon,
            @Nullable String model,
            String background) {}

    /**
     * One achievement.
     *
     * @param parent achievement this one hangs from in the tree (empty means the tab root)
     * @param frame task · goal · challenge (toast and border shape)
     * @param hidden hidden in the advancement screen until done
     * @param objective quest notation extended with the achievement-only types in EXTRA_TYPES
     */
    public record Achievement(
            String id,
            String tab,
            @Nullable String parent,
            String title,
            String description,
            String icon,
            @Nullable String model,
            String frame,
            boolean hidden,
            Objective objective) {}

    /** Objective types only achievements understand (fed from quest events). */
    public static final Set<String> EXTRA_TYPES =
            Set.of(
                    "quest",
                    "board",
                    "network_quest",
                    "lobby_quest",
                    "species",
                    "skill",
                    "title",
                    "activity",
                    "set");

    public static final Set<String> FRAMES = Set.of("task", "goal", "challenge");

    public static final ContentType.Single<AchievementDef> TYPE =
            new ContentType.Single<>(
                    "quest_achievements", "achievements.yml", false, AchievementDef::parse);

    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,40}");

    public AchievementDef {
        tabs = List.copyOf(tabs);
        achievements = List.copyOf(achievements);
    }

    public Optional<Achievement> achievement(String id) {
        return achievements.stream().filter(a -> a.id().equals(id)).findFirst();
    }

    /** Achievements by objective type. */
    public Map<String, List<Achievement>> byType() {
        Map<String, List<Achievement>> map = new HashMap<>();
        for (Achievement a : achievements) {
            map.computeIfAbsent(a.objective().type(), k -> new ArrayList<>()).add(a);
        }
        map.replaceAll((k, v) -> List.copyOf(v));
        return Map.copyOf(map);
    }

    static AchievementDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(Set.of("tabs", "achievements"));
        List<Tab> tabs = new ArrayList<>();
        Set<String> tabIds = new HashSet<>();
        for (YamlNode t : node.list("tabs")) {
            t.allowOnly(Set.of("id", "title", "description", "icon", "model", "background"));
            String id = t.string("id");
            if (!ID.matcher(id).matches()) {
                t.error("탭 id는 소문자·숫자·밑줄 1~40자여야 합니다: " + id);
            }
            if (!tabIds.add(id)) {
                t.error("탭 id가 중복됩니다: " + id);
            }
            tabs.add(
                    new Tab(
                            id,
                            t.string("title"),
                            t.string("description", ""),
                            t.string("icon", "minecraft:book"),
                            t.optString("model").orElse(null),
                            t.string(
                                    "background",
                                    "minecraft:gui/advancements/backgrounds/adventure")));
        }
        List<Achievement> list = new ArrayList<>();
        Map<String, Achievement> indexed = new HashMap<>();
        for (YamlNode a : node.list("achievements")) {
            a.allowOnly(
                    Set.of(
                            "id",
                            "tab",
                            "parent",
                            "title",
                            "description",
                            "icon",
                            "model",
                            "frame",
                            "hidden",
                            "objective"));
            String id = a.string("id");
            if (!ID.matcher(id).matches()) {
                a.error("업적 id는 소문자·숫자·밑줄 1~40자여야 합니다: " + id);
            }
            String tab = a.string("tab");
            if (!tabIds.contains(tab)) {
                a.error("tabs에 없는 탭입니다: " + tab);
            }
            String parent = a.optString("parent").orElse(null);
            if (parent != null) {
                // a parent must be listed earlier, in the same tab (the advancement tree is
                // per tab and is loaded in order)
                Optional<Achievement> p = Optional.ofNullable(indexed.get(parent));
                if (p.isEmpty()) {
                    a.error("parent는 이 업적보다 앞에 있는 업적이어야 합니다: " + parent);
                } else if (!p.get().tab().equals(tab)) {
                    a.error("parent는 같은 탭의 업적이어야 합니다: " + parent);
                }
            }
            String frame = a.string("frame", "task");
            if (!FRAMES.contains(frame)) {
                a.error("frame은 task · goal · challenge 중 하나여야 합니다: " + frame);
            }
            Objective objective =
                    a.require("objective").map(o -> Objective.parse(o, 0, ctx)).orElse(null);
            if (objective == null) {
                continue;
            }
            if (indexed.containsKey(id)) {
                a.error("업적 id가 중복됩니다: " + id);
                continue;
            }
            list.add(
                    new Achievement(
                            id,
                            tab,
                            parent,
                            a.string("title"),
                            a.string("description", ""),
                            a.string("icon", "minecraft:paper"),
                            a.optString("model").orElse(null),
                            frame,
                            a.bool("hidden", false),
                            objective));
            indexed.put(id, list.getLast());
        }
        return new AchievementDef(tabs, list);
    }
}
