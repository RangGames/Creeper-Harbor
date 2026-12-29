package wiki.creeper.harbor.quest.service;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.FishHours;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.quest.content.CatchFilter;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.logic.StoryLuck;

/** Explain how an objective gets credit. Use the same definitions as the progress handlers. */
public final class QuestGuidance {
    private QuestGuidance() {}

    public static boolean closingExchange(MessageService msg, QuestDef def) {
        var last = def.objectives().getLast();
        return last.key().equals("home")
                && last.type().equals("talk")
                && def.turnInNpc().isPresent()
                && def.turnInNpc().equals(QuestEngine.npcOf(def, last))
                && msg.has(QuestScenes.key(def, last) + ".line");
    }

    /** The click on a plain final contact doubles as the turn-in for these two handlers. */
    public static boolean finalContact(MessageService msg, QuestDef def) {
        var last = def.objectives().getLast();
        return last.type().equals("talk")
                && last.node() == null
                && def.turnInNpc().isPresent()
                && def.turnInNpc().equals(QuestEngine.npcOf(def, last))
                && !msg.has(QuestScenes.key(def, last) + ".line")
                && (ReoIntro.includes(def.id()) || (def.main() && !QuestEngine.hasDeliver(def)));
    }

    public static boolean starter(QuestDef def) {
        return ReoIntro.givesStarter(def.id());
    }

    public static List<Rewards.ItemReward> items(QuestEngine engine, Player player, QuestDef def) {
        return def.rewards().items().stream()
                .filter(r -> !ReoIntro.skipStarter(engine, player, def.id(), r.item()))
                .toList();
    }

    public static List<Component> tips(
            MessageService msg, ContentSnapshot data, QuestDef def, Objective o) {
        List<Component> result = new ArrayList<>();
        switch (o.type()) {
            case "catch" -> {
                result.add(
                        msg.get(
                                o.source() == CatchFilter.ROD
                                        ? "quest.help.rod"
                                        : "quest.help.trap"));
                fishing(result, msg, data, def, o);
            }
            case "talk" -> {
                if (def.lobby() && PlazaLessons.COUNTERS.containsValue(def.id())) {
                    result.add(msg.get("quest.help.counter"));
                    break;
                }
                String key = QuestScenes.key(def, o);
                String hint =
                        o.node() != null
                                ? "puzzle"
                                : !msg.has(key + ".line")
                                        ? "talk"
                                        : msg.has(key + ".retry_a") || msg.has(key + ".retry_b")
                                                ? "lesson"
                                                : "answer";
                result.add(msg.get("quest.help." + hint));
            }
            case "deliver" -> {
                result.add(msg.get("quest.help.deliver"));
                if (o.target().isId("fish")) fishing(result, msg, data, def, o);
            }
            case "visit" -> {
                var point = o.target().point();
                if (point != null)
                    result.add(
                            msg.get(
                                    "quest.help.visit",
                                    unparsed("radius", decimal(point.radius()))));
            }
            case "inn_order" -> result.add(msg.get("quest.help.inn_order"));
            case "fieldwork" ->
                    result.add(
                            msg.get(
                                    "quest.help.fieldwork",
                                    unparsed("radius", decimal(Fieldwork.RANGE))));
            case "collection" ->
                    result.add(
                            msg.get(
                                    o.scope().equals("total")
                                            ? "quest.help.total"
                                            : "quest.help.season"));
            case "donate" -> {
                result.add(msg.get("quest.help.donate"));
                if (o.target().isId("fish")) fishing(result, msg, data, def, o);
            }
            case "sell", "craft", "gather", "cook", "release", "red_crab", "eat" ->
                    result.add(msg.get("quest.help." + o.type()));
            default -> {
                /* Bespoke instructions and commands are in the objective label. */
            }
        }
        return List.copyOf(result);
    }

    private static String decimal(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }

    public static String itemName(ContentSnapshot data, HarborId id) {
        return data.get(ItemDef.TYPE, id)
                .map(ItemDef::name)
                .map(MiniMessage.miniMessage()::stripTags)
                .filter(s -> !s.isBlank())
                .orElseGet(() -> ContentNames.plain(id));
    }

    private static void fishing(
            List<Component> lines,
            MessageService msg,
            ContentSnapshot data,
            QuestDef def,
            Objective o) {
        var id = o.target().id();
        FishDef fish =
                id != null && o.target().isId("fish")
                        ? data.get(FishDef.TYPE, id).orElse(null)
                        : null;
        var region =
                o.region() != null
                        ? o.region().id()
                        : o.target().kind() == Target.Kind.REGION
                                ? id
                                : fish == null ? null : fish.region().id();
        if (region != null) {
            String place =
                    data.get(RegionDef.TYPE, region)
                            .map(RegionDef::name)
                            .map(MiniMessage.miniMessage()::stripTags)
                            .orElseGet(() -> ContentNames.plain(region));
            if (fish != null && !fish.area().isEmpty()) {
                var areas =
                        fish.area().stream()
                                .map(a -> "world_hud.places." + a)
                                .filter(msg::has)
                                .map(msg::plainText)
                                .collect(Collectors.joining(" / "));
                if (!areas.isEmpty()) place += " · " + areas;
            }
            lines.add(msg.get("quest.help.water", unparsed("place", place)));
        }
        if (fish == null) return;
        if (fish.weather().size() == 1) {
            String weather = fish.weather().getFirst();
            if (weather.equals("rain") || weather.equals("clear") || weather.equals("storm")) {
                lines.add(msg.get("quest.help." + weather));
                if (StoryLuck.supports(def.type(), def.repeat(), fish.grade())
                        && data.single(Balance.TYPE).bool("quest.story_luck.enabled", true))
                    lines.add(msg.get("quest.help.frozen"));
            }
        }
        if (!fish.time().isEmpty())
            lines.add(
                    msg.get("quest.help.time", unparsed("hours", FishHours.display(fish.time()))));
        if (!fish.bait().isEmpty())
            lines.add(
                    msg.get(
                            "quest.help.bait",
                            unparsed(
                                    "bait",
                                    fish.bait().stream()
                                            .map(i -> itemName(data, i.id()))
                                            .collect(Collectors.joining(" / ")))));
    }
}
