package wiki.creeper.harbor.quest.service;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;

/**
 * Human-readable objective and target names (action bar, lists, GUI). Main thread only (reads NPC
 * name variants).
 */
final class QuestTexts {

    private final QuestEngine engine;

    QuestTexts(QuestEngine engine) {
        this.engine = engine;
    }

    static String plain(Component c) {
        // String-only destinations cannot carry the harbor:mouse font.
        return PlainTextComponentSerializer.plainText()
                .serialize(c)
                .replace("\ueba0\ueba1", "좌·우클릭")
                .replace("\ueba0", "좌클릭")
                .replace("\ueba1", "우클릭");
    }

    /**
     * Objective text: text if present, otherwise the quest.objective.<type> key with the target
     * name and amount.
     */
    String objectiveText(Player viewer, QuestDef def, Objective o) {
        String label = baseText(viewer, def, o);
        var messages = engine.api.messages();
        var quality = o.qualityMin();
        if (quality != null
                && quality.stars() > 1
                && !label.contains("별 " + quality.stars() + "개 이상"))
            label +=
                    plain(
                            messages.get(
                                    "quest.objective.quality_filter",
                                    Placeholder.unparsed(
                                            "stars", String.valueOf(quality.stars()))));
        if (o.sizeMin() > 0)
            label +=
                    plain(
                            messages.get(
                                    "quest.objective.size_filter",
                                    Placeholder.unparsed(
                                            "size",
                                            java.math.BigDecimal.valueOf(o.sizeMin())
                                                    .stripTrailingZeros()
                                                    .toPlainString())));
        return label;
    }

    private String baseText(Player viewer, QuestDef def, Objective o) {
        String variant = TaleStories.actionLabel(engine, viewer, def, o);
        String text = variant != null ? variant : o.text();
        if (o.type().equals("talk")) {
            var npc = QuestEngine.npcOf(def, o);
            if (npc.isPresent()) {
                String name = plain(engine.deps.npcs().displayName(viewer, npc.get())).strip();
                if (!name.isBlank() && !name.equals(npc.get().toString())) {
                    String detail = text == null ? "" : text;
                    if (npc.get().id().path().equals("npc/hermit")) {
                        detail =
                                detail.replace("늪지 은둔자", "은둔자")
                                        .replace("은둔자", name)
                                        .replace("한결", name);
                    }
                    return TalkLabel.format(name, detail, def.name());
                }
            }
        }
        if (text != null) {
            return text;
        }
        String target = targetName(viewer, def, o);
        return plain(
                engine.api
                        .messages()
                        .get(
                                "quest.objective." + o.type(),
                                Placeholder.unparsed("target", target),
                                Placeholder.unparsed("count", String.valueOf(o.count()))));
    }

    String targetName(Player viewer, QuestDef def, Objective o) {
        var t = o.target();
        var messages = engine.api.messages();
        return switch (t.kind()) {
            case ANY -> {
                if (o.type().equals("talk") || o.type().equals("deliver")) {
                    yield QuestEngine.npcOf(def, o)
                            .map(n -> plain(engine.deps.npcs().displayName(viewer, n)))
                            .orElse("");
                }
                if (wiki.creeper.harbor.quest.content.LifeObjective.TYPES.contains(o.type())) {
                    yield plain(messages.get("quest.target.any_" + o.type()));
                }
                yield plain(messages.get("quest.target.any"));
            }
            case GRADE -> {
                var grade = t.grade();
                String g = grade == null ? "" : plain(messages.get("quest.grade." + grade.key()));
                yield t.orAbove()
                        ? plain(
                                messages.get(
                                        "quest.target.grade_above",
                                        Placeholder.unparsed("grade", g)))
                        : g;
            }
            case REGION -> {
                HarborId id = t.id();
                yield id == null
                        ? t.raw()
                        : engine.snapshot()
                                .get(RegionDef.TYPE, id)
                                .map(RegionDef::name)
                                .orElse(id.toString());
            }
            case POINT -> plain(messages.get("quest.target.point"));
            case NAME -> t.raw();
            case ID -> idName(viewer, t.id());
        };
    }

    String idName(Player viewer, @Nullable HarborId id) {
        if (id == null) {
            return "";
        }
        if (wiki.creeper.harbor.quest.content.LifeObjective.VANILLA_GATHER.contains(
                id.toString())) {
            return plain(engine.api.messages().get("gather.loot." + id.name()));
        }
        ContentSnapshot s = engine.snapshot();
        return switch (id.category()) {
            case "fish" -> s.get(FishDef.TYPE, id).map(FishDef::name).orElse(id.toString());
            case "item" -> s.get(ItemDef.TYPE, id).map(ItemDef::name).orElse(id.toString());
            case "npc" -> plain(engine.deps.npcs().displayName(viewer, new NpcId(id)));
            default -> id.name();
        };
    }
}
