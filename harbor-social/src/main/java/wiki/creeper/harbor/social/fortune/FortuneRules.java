package wiki.creeper.harbor.social.fortune;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Today's fortune content (fortune.yml, proposed): the tarot cards of the grades and fields, the
 * reading phrases that are put together from pieces, and the bad-luck missions. Numbers (bonus
 * sizes, caps) live in balance.yml {@code fortune.*}. No server API, so harbor-tools validates it
 * too.
 *
 * @param grades grades from best to worst (weights are relative)
 * @param fields fields of luck; one is today's focus
 * @param luckCard the third card (lucky things)
 * @param backModel item model of a face-down card
 * @param closings closing lines (any grade)
 * @param npcLines lines an NPC sometimes adds
 * @param missions bad-luck missions
 */
public record FortuneRules(
        List<Grade> grades,
        List<Field> fields,
        Card luckCard,
        String backModel,
        List<String> closings,
        List<String> npcLines,
        List<Mission> missions) {

    /** A tarot card: its name, plain item icon and pack model (used when the pack has it). */
    public record Card(String name, String icon, String model) {}

    /**
     * @param id stable key (great · good · fair · small · bad)
     * @param name shown name (대길 …)
     * @param color MiniMessage color of the name
     * @param weight relative draw weight
     * @param multiplier field bonus multiplier (0 = no bonus until the bad-luck mission)
     * @param greetings opening lines of the reading
     */
    public record Grade(
            String id,
            String name,
            String color,
            int weight,
            double multiplier,
            Card card,
            List<String> greetings) {}

    /**
     * @param id stable key (fishing · wealth · bond · craft · adventure)
     * @param lines reading lines when this field is today's focus
     */
    public record Field(String id, String name, String bonus, Card card, List<String> lines) {}

    /**
     * @param id stable key (release · heart · talk)
     * @param text what to do (shown)
     * @param count how many times
     */
    public record Mission(String id, String text, int count) {}

    /** The bad grade: its bonus waits for the mission. */
    public static final String BAD = "bad";

    /** What a cleared bad fortune becomes. */
    public static final String GOOD = "good";

    /** What a charm turns a bad draw into. */
    public static final String SMALL = "small";

    public static final String GREAT = "great";

    public static final List<String> GRADE_IDS = List.of(GREAT, GOOD, "fair", SMALL, BAD);
    public static final List<String> FIELD_IDS =
            List.of("fishing", "wealth", "bond", "craft", "adventure");
    public static final List<String> MISSION_IDS = List.of("release", "heart", "talk");

    public static final ContentType.Single<FortuneRules> TYPE =
            new ContentType.Single<>("fortune", "fortune.yml", false, FortuneRules::parse);

    public Optional<Grade> grade(String id) {
        return grades.stream().filter(g -> g.id().equals(id)).findFirst();
    }

    public Optional<Field> field(String id) {
        return fields.stream().filter(f -> f.id().equals(id)).findFirst();
    }

    public Optional<Mission> mission(String id) {
        return missions.stream().filter(m -> m.id().equals(id)).findFirst();
    }

    static FortuneRules parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(
                Set.of(
                        "grades",
                        "fields",
                        "luck_card",
                        "back_model",
                        "closings",
                        "npc_lines",
                        "missions"));
        Map<String, Grade> grades = new LinkedHashMap<>();
        node.get("grades")
                .ifPresent(
                        g ->
                                g.entries()
                                        .forEach(
                                                (id, n) -> {
                                                    if (!GRADE_IDS.contains(id)) {
                                                        n.error("등급은 " + GRADE_IDS + " 중 하나입니다");
                                                        return;
                                                    }
                                                    grades.put(id, grade(id, n));
                                                }));
        Map<String, Field> fields = new LinkedHashMap<>();
        node.get("fields")
                .ifPresent(
                        f ->
                                f.entries()
                                        .forEach(
                                                (id, n) -> {
                                                    if (!FIELD_IDS.contains(id)) {
                                                        n.error("분야는 " + FIELD_IDS + " 중 하나입니다");
                                                        return;
                                                    }
                                                    fields.put(id, field(id, n));
                                                }));
        List<Mission> missions = new ArrayList<>();
        node.get("missions")
                .ifPresent(
                        m ->
                                m.entries()
                                        .forEach(
                                                (id, n) -> {
                                                    if (!MISSION_IDS.contains(id)) {
                                                        n.error("미션은 " + MISSION_IDS + " 중 하나입니다");
                                                        return;
                                                    }
                                                    n.allowOnly(Set.of("text", "count"));
                                                    missions.add(
                                                            new Mission(
                                                                    id,
                                                                    n.string("text", id),
                                                                    n.integer("count", 1, 1, 100)));
                                                }));
        // Every grade and field must be there; missing ones fall back to a plain default
        List<Grade> gradeList = new ArrayList<>();
        for (String id : GRADE_IDS) {
            Grade g = grades.get(id);
            gradeList.add(g != null ? g : fallbackGrade(id));
        }
        List<Field> fieldList = new ArrayList<>();
        for (String id : FIELD_IDS) {
            Field f = fields.get(id);
            fieldList.add(f != null ? f : new Field(id, id, "", plainCard(id), List.of("")));
        }
        if (missions.isEmpty()) {
            missions.add(new Mission("heart", "누군가에게 ♥ 주기", 1));
        }
        Card luck = node.get("luck_card").map(FortuneRules::card).orElse(plainCard("운명의 수레바퀴"));
        List<String> closings = node.strings("closings");
        List<String> npc = node.strings("npc_lines");
        return new FortuneRules(
                gradeList,
                fieldList,
                luck,
                node.string("back_model", "harbor:fortune/back"),
                closings.isEmpty() ? List.of("") : closings,
                npc,
                missions);
    }

    private static Grade grade(String id, YamlNode n) {
        n.allowOnly(Set.of("name", "color", "weight", "multiplier", "card", "greetings"));
        List<String> greetings = n.strings("greetings");
        return new Grade(
                id,
                n.string("name", id),
                n.string("color", "#F3EEE4"),
                n.integer("weight", 1, 0, 10_000),
                n.number("multiplier", 1.0),
                n.get("card").map(FortuneRules::card).orElse(plainCard(id)),
                greetings.isEmpty() ? List.of("") : greetings);
    }

    private static Field field(String id, YamlNode n) {
        n.allowOnly(Set.of("name", "bonus", "card", "lines"));
        List<String> lines = n.strings("lines");
        return new Field(
                id,
                n.string("name", id),
                n.string("bonus", ""),
                n.get("card").map(FortuneRules::card).orElse(plainCard(id)),
                lines.isEmpty() ? List.of("") : lines);
    }

    private static Card card(YamlNode n) {
        n.allowOnly(Set.of("name", "icon", "model"));
        return new Card(
                n.string("name", "?"),
                n.string("icon", "minecraft:paper"),
                n.string("model", "harbor:fortune/card"));
    }

    private static Card plainCard(String name) {
        return new Card(name, "minecraft:paper", "harbor:fortune/card");
    }

    private static Grade fallbackGrade(String id) {
        return new Grade(id, id, "#F3EEE4", 1, id.equals(BAD) ? 0 : 1, plainCard(id), List.of(""));
    }

    /** Picks a list item by index, wrapping (stored indices stay valid when a list shrinks). */
    static String pick(List<String> list, int index) {
        return list.isEmpty() ? "" : list.get(Math.floorMod(index, list.size()));
    }

    static @Nullable String npcLine(List<String> list, int index) {
        return index < 0 || list.isEmpty() ? null : pick(list, index);
    }
}
