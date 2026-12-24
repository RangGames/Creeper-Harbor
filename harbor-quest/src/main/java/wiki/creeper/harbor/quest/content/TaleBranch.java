package wiki.creeper.harbor.quest.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentCheck;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.yaml.YamlNode;
import wiki.creeper.harbor.quest.content.Rewards.AffinityReward;

/**
 * Proposed per-tale choices, indexed by the existing quest id. No separate quest or reward slot.
 */
public record TaleBranch(
        QuestId id,
        @Nullable QuestId previous,
        List<Decision> decisions,
        List<Objective> variants) {
    public static final String PREFIX = "quest/region/tale_";
    public static final ContentType.Entries<TaleBranch> TYPE =
            new ContentType.Entries<>(
                    "tale_branch",
                    List.of("tale-choices.yml"),
                    QuestId.PREFIX,
                    TaleBranch::parse,
                    b -> b.id().id());

    public record Decision(String key, AffinityReward a, AffinityReward b) {}

    public TaleBranch {
        decisions = List.copyOf(decisions);
        variants = List.copyOf(variants);
    }

    public String path() {
        return "quest_fork." + id.id().path().replace('/', '.');
    }

    private static QuestId questId(YamlNode node, ParseContext ctx) {
        var id = node.asId(QuestId.PREFIX).orElse(HarborId.parse("quest/invalid"));
        ctx.ref("quest", id, node.pos());
        return new QuestId(id);
    }

    private static AffinityReward reward(YamlNode node, ParseContext ctx) {
        node.allowOnly(Set.of("npc", "value"));
        var npc =
                node.require("npc")
                        .flatMap(x -> x.asId(NpcId.PREFIX))
                        .orElse(HarborId.parse("npc/invalid"));
        ctx.ref("npc", npc, node.pos());
        return new AffinityReward(new NpcId(npc), node.integer("value", 1, 1, 2));
    }

    private static TaleBranch parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(Set.of("id", "previous", "decisions", "variants"));
        var id = questId(node.require("id").orElse(node), ctx);
        if (!id.id().path().startsWith(PREFIX)) node.error("지역 연작 전용입니다");
        var previous = node.get("previous").map(x -> questId(x, ctx)).orElse(null);
        List<Decision> choices = new ArrayList<>();
        for (var c : node.list("decisions")) {
            c.allowOnly(Set.of("key", "a", "b"));
            var a = reward(c.require("a").orElse(c), ctx);
            var b = reward(c.require("b").orElse(c), ctx);
            if (a.equals(b)) c.error("두 선택의 호감도 대상이나 수치가 달라야 합니다");
            choices.add(new Decision(c.string("key"), a, b));
        }
        if (choices.isEmpty()) node.error("대화 분기가 필요합니다");
        List<Objective> variants = new ArrayList<>();
        for (var v : node.list("variants")) variants.add(Objective.parse(v, variants.size(), ctx));
        return new TaleBranch(id, previous, choices, variants);
    }

    public static final ContentCheck<TaleBranch> CHECK =
            (branch, ctx) -> {
                var snapshot = ctx.snapshot();
                var def = snapshot.get(QuestDef.TYPE, branch.id().id()).orElse(null);
                if (def == null) return;
                var prior =
                        def.requires().quests().stream()
                                .filter(x -> x.id().path().startsWith(PREFIX))
                                .toList();
                var previous = branch.previous();
                if (!prior.equals(previous == null ? List.of() : List.of(previous))
                        || (previous != null && snapshot.get(TYPE, previous.id()).isEmpty()))
                    ctx.error("직전 연작과 선택 기록의 연결을 확인하세요");
                var talks =
                        def.objectives().stream()
                                .filter(o -> o.type().equals("talk"))
                                .map(Objective::key)
                                .toList();
                if (def.mode() != ObjectiveMode.SEQUENCE
                        || !talks.equals(branch.decisions().stream().map(Decision::key).toList()))
                    ctx.error("대화 목표와 선택지 순서가 다릅니다");
                var keys =
                        def.objectives().stream()
                                .map(Objective::key)
                                .filter(k -> k.equals("interlude") || k.equals("promise"))
                                .toList();
                if (!keys.equals(branch.variants().stream().map(Objective::key).toList()))
                    ctx.error("선택에 따른 현장 행동이 누락됐습니다");
                for (var v : branch.variants()) {
                    var original = def.objective(v.key()).orElse(null);
                    if (original == null
                            || !original.type().equals("fieldwork")
                            || !v.type().equals("fieldwork")
                            || v.text() == null
                            || v.text().isBlank()
                            || !java.util.Objects.equals(v.waypoint(), original.waypoint())
                            || original.target().raw().equals(v.target().raw()))
                        ctx.error("같은 장소에서 수행할 다른 현장 행동과 설명이 필요합니다");
                }
                if (!snapshot.typeNames().contains(Messages.TYPE.name())) return;
                var messages = snapshot.single(Messages.TYPE);
                if (!messages.get(branch.path() + ".outro").orElse("").contains("<line>"))
                    ctx.error("완료 문구에 <line>이 필요합니다");
                if (messages.get(branch.path() + ".end_a")
                        .equals(messages.get(branch.path() + ".end_b"))) ctx.error("두 결말이 같습니다");
                if (previous != null
                        && messages.get(branch.path() + ".intro_a")
                                .equals(messages.get(branch.path() + ".intro_b")))
                    ctx.error("두 후속 대사가 같습니다");
                List<String> required = new ArrayList<>(List.of("end_a", "end_b", "outro"));
                if (previous != null) required.addAll(List.of("intro_a", "intro_b"));
                for (String key : keys) required.add(key + "_b");
                if (keys.contains("promise")) required.add("promise_a");
                for (String key : required)
                    if (messages.get(branch.path() + "." + key).orElse("").isBlank())
                        ctx.error("분기 대사가 없습니다: " + key);
                for (String key : talks)
                    for (String field : List.of("line", "a", "b", "reply_a", "reply_b"))
                        if (messages.get(
                                        "quest_scene."
                                                + branch.id().id().path().replace('/', '.')
                                                + "."
                                                + key
                                                + "."
                                                + field)
                                .orElse("")
                                .isBlank()) ctx.error("선택 대사가 없습니다: " + key + "." + field);
            };
}
