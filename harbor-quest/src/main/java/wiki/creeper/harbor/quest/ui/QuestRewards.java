package wiki.creeper.harbor.quest.ui;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.MenuLore;
import wiki.creeper.harbor.quest.content.ChronicleDef;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.content.TaleBranch;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.TaleMemory;
import wiki.creeper.harbor.quest.service.QuestGuidance;
import wiki.creeper.harbor.season.api.TitleId;

/** Accepted requests use the payout captured when they were picked, even after a region unlock. */
final class QuestRewards {
    private QuestRewards() {}

    static List<Component> list(
            MessageService msg,
            ContentSnapshot data,
            QuestDef def,
            Optional<Progress> progress,
            Progress.Snapshot snap,
            List<Rewards.ItemReward> items,
            Function<NpcId, Component> npc) {
        Rewards rewards = def.rewards();
        List<Component> lines = new ArrayList<>();
        add(lines, msg, "gold", snap.gold());
        add(lines, msg, "exp", snap.exp());
        add(lines, msg, "mulbineul", snap.mulbineul());
        add(lines, msg, "reputation", snap.reputation());
        add(lines, msg, "advance", rewards.jobAdvance());
        for (var item : items) {
            lines.add(
                    msg.get(
                            "quest.read.item",
                            unparsed("name", QuestGuidance.itemName(data, item.item().id())),
                            unparsed("amount", Integer.toString(item.amount()))));
        }
        for (var f : rewards.furniture()) {
            lines.add(
                    msg.get(
                            "quest.read.item",
                            unparsed("name", ContentNames.plain(f.furniture())),
                            unparsed("amount", Integer.toString(f.amount()))));
        }
        if (rewards.title() != null) {
            TitleId.tryOf(rewards.title())
                    .ifPresent(
                            t ->
                                    lines.add(
                                            msg.get(
                                                    "quest.read.title",
                                                    unparsed("name", ContentNames.plain(t.id())))));
        }
        if (rewards.chronicle() != null) {
            data.single(ChronicleDef.TYPE)
                    .piece(rewards.chronicle())
                    .ifPresent(
                            p ->
                                    lines.add(
                                            msg.get(
                                                    "quest.read.piece",
                                                    unparsed("name", p.name()))));
        }
        for (var bonus : rewards.affinity()) {
            if (bonus.value() > 0)
                lines.add(
                        msg.get(
                                "quest.read.affinity",
                                component("name", npc.apply(bonus.npc())),
                                unparsed("value", Integer.toString(bonus.value()))));
        }
        // Only choices the player actually made count toward the preview.
        if (progress.isPresent() && def.id().id().path().startsWith(TaleBranch.PREFIX)) {
            data.get(TaleBranch.TYPE, def.id().id())
                    .ifPresent(
                            story -> {
                                for (var bonus : TaleMemory.bonuses(story, progress.get())) {
                                    lines.add(
                                            msg.get(
                                                    "quest.read.bonus",
                                                    component("name", npc.apply(bonus.npc())),
                                                    unparsed(
                                                            "value",
                                                            Integer.toString(bonus.value()))));
                                }
                            });
        }
        add(
                lines,
                msg,
                "hints",
                rewards.hints().stream().mapToInt(Rewards.HintReward::count).sum());
        return List.copyOf(lines);
    }

    private static void add(List<Component> lines, MessageService msg, String key, long value) {
        if (value > 0) lines.add(msg.get("quest.read." + key, unparsed("value", number(value))));
    }

    static String number(long n) {
        return String.format(java.util.Locale.ROOT, "%,d", n);
    }

    /** Keep values with their units and list every extra reward on the detail page. */
    static List<Component> rows(MessageService msg, List<Component> amounts) {
        List<Component> rows = new ArrayList<>();
        var separator = msg.get("quest.read.dot");
        Component line = Component.empty();
        for (var reward : amounts) {
            if (line.equals(Component.empty())) {
                line = reward;
                continue;
            }
            var both = line.append(separator).append(reward);
            if (MenuLore.tidy(List.of(both)).size() == 1) line = both;
            else {
                rows.add(line);
                line = reward;
            }
        }
        if (!amounts.isEmpty()) rows.add(line);
        return List.copyOf(rows);
    }
}
