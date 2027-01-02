package wiki.creeper.harbor.quest.ui;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.MenuLore;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.BoardRules;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.TrackerLine;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestGuidance;
import wiki.creeper.harbor.quest.service.QuestServices;
import wiki.creeper.harbor.quest.service.TaleStories;
import wiki.creeper.harbor.quest.ui.QuestChecklist.Step;

/** A single snapshot keeps the list, detail screen and confirmation in agreement. */
record QuestDisplay(
        MessageService msg,
        ContentSnapshot data,
        QuestDef def,
        QuestChecklist list,
        Function<Objective, String> label,
        Function<NpcId, Component> npc,
        List<Component> rewards,
        int tier,
        boolean local,
        boolean tracked) {

    static Component heading(QuestDef def, Component title) {
        var icon =
                Component.text(def.main() ? "\ue354" : "\ue355", NamedTextColor.WHITE)
                        .font(net.kyori.adventure.key.Key.key("harbor:status"))
                        .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        return Component.textOfChildren(icon, Component.space(), title);
    }

    static QuestDisplay capture(
            HarborApi api, QuestServices q, Player player, QuestDef def, QuestState state) {
        var hp = api.players().get(player);
        var journal = hp.get(QuestEngine.COMPONENT);
        Optional<Progress> progress =
                state == QuestState.AVAILABLE
                        ? Optional.empty()
                        : journal.entry(def.id()).map(QuestEntry::progress);
        var engine = q.engine();
        var checklist =
                QuestChecklist.of(
                        def,
                        state,
                        progress,
                        state == QuestState.COMPLETED
                                ? Map.of()
                                : engine.visibleCounts(player, def, progress),
                        state == QuestState.AVAILABLE
                                && TaleStories.skipsPromise(engine, player, def));
        Function<NpcId, Component> name = id -> q.npcName(player, id);
        var snap = progress.map(Progress::snap).orElseGet(() -> q.preview(hp, def));
        var rewards =
                QuestRewards.list(
                        api.messages(),
                        engine.snapshot(),
                        def,
                        progress,
                        snap,
                        state == QuestState.COMPLETED
                                ? def.rewards().items()
                                : QuestGuidance.items(engine, player, def),
                        name);
        return new QuestDisplay(
                api.messages(),
                engine.snapshot(),
                def,
                checklist,
                o -> engine.objectiveText(player, def, o),
                name,
                rewards,
                hp.jobTier().level(),
                engine.runsHere(def),
                state.open() && def.id().equals(journal.tracked()));
    }

    QuestState state() {
        return list.state();
    }

    boolean abandonable() {
        int advance = def.rewards().jobAdvance();
        return local
                && QuestMachine.canAbandon(def, state())
                && !(advance > 0 && tier >= advance && state() == QuestState.READY);
    }

    Component title() {
        String style =
                switch (state()) {
                    case READY, COMPLETED -> "success";
                    default -> def.main() ? "main" : "normal";
                };
        return read(style, unparsed("name", def.name()));
    }

    String status() {
        return switch (state()) {
            case COMPLETED, AVAILABLE, READY, COMPLETING ->
                    msg.plainText("quest.read." + state().key());
            default ->
                    list.focus()
                            .map(
                                    s ->
                                            s.objective().count() == 1
                                                    ? (list.done() + "/" + list.steps().size())
                                                    : s.value() + "/" + s.objective().count())
                            .orElse(msg.plainText("quest.read.active"));
        };
    }

    private Component read(String key, TagResolver... args) {
        return msg.get("quest.read." + key, args);
    }

    private Component header() {
        var line =
                msg.get("quest.type." + def.type().key())
                        .append(read("dot"))
                        .append(read(state().key()));
        if (list.steps().size() > 1 && state() != QuestState.AVAILABLE) {
            line =
                    line.append(
                            read(
                                    "done",
                                    unparsed("done", Integer.toString(list.done())),
                                    unparsed("total", Integer.toString(list.steps().size()))));
        }
        return tracked ? line.append(read("tracked")) : line;
    }

    private Component text(Step s) {
        return ClickHints.decorate(Component.text(label.apply(s.objective())));
    }

    private Component quantity(Step s) {
        return read(
                s.objective().tracked() ? "quantity" : s.done() ? "stocked" : "stock",
                unparsed("now", Integer.toString(s.value())),
                unparsed("total", Integer.toString(s.objective().count())),
                unparsed("left", Integer.toString(s.remaining())),
                component("unit", read("unit." + s.unit())));
    }

    private Component bar(Step s) {
        int width =
                Math.clamp(data.single(Balance.TYPE).integer("quest.book.bar_width", 10), 1, 12);
        int filled = TrackerLine.filledCells(s.value(), s.objective().count(), width);
        return read(
                "bar",
                unparsed("filled", "■".repeat(filled)),
                unparsed("empty", "■".repeat(width - filled)));
    }

    private Component goToStart() {
        var start = def.startNpc();
        return start == null
                ? read("start_here")
                : read("start_at", component("npc", npc.apply(start)));
    }

    private Component afterGathering() {
        return def.turnInNpc()
                .map(id -> read("deliver_to", component("npc", npc.apply(id))))
                .orElseGet(() -> read("deliver_here"));
    }

    private Component report() {
        if (state() != QuestState.READY && QuestGuidance.closingExchange(msg, def))
            return read("closing");
        if (state() != QuestState.READY && QuestGuidance.finalContact(msg, def))
            return read("contact");
        var recipient = def.turnInNpc();
        if (recipient.isPresent())
            return read("report_to", component("npc", npc.apply(recipient.get())));
        return read(
                state() != QuestState.READY && QuestChecklist.automatic(def)
                        ? "automatic"
                        : "report_here");
    }

    private Component order() {
        if (list.steps().size() == 1) return read("single");
        return read(def.mode() == ObjectiveMode.SEQUENCE ? "sequence" : "all");
    }

    private Optional<Component> cost() {
        int advance = def.rewards().jobAdvance();
        if (advance == 0 || tier >= advance || state() == QuestState.COMPLETED)
            return Optional.empty();
        int fee =
                data.single(Balance.TYPE)
                        .integer("jobs.advance_cost." + advance, advance == 2 ? 15000 : 90000);
        return fee > 0
                ? Optional.of(read("fee", unparsed("fee", QuestRewards.number(fee))))
                : Optional.empty();
    }

    private Component controls() {
        if (state() == QuestState.COMPLETED) return read("archive");
        if (!local || state() == QuestState.COMPLETING) return read("detail");
        String left =
                state() == QuestState.AVAILABLE
                        ? (def.startNpc() == null ? "accept" : "route")
                        : list.canReportHere(def) ? "report" : tracked ? "" : "track";
        return left.isEmpty()
                ? read("detail")
                : read(left).append(read("dot")).append(read("detail"));
    }

    /** Keep the tooltip for the next action. The reader always has the full paragraph. */
    List<Component> lore() {
        var lines = new ArrayList<Component>();
        lines.add(header());
        lines.add(Component.empty());
        if (!local && state() != QuestState.COMPLETED) lines.add(read("away"));
        if (state() == QuestState.AVAILABLE) lines.add(goToStart());
        if (state() == QuestState.READY) {
            lines.add(read("last"));
            lines.add(report());
        } else if (state() == QuestState.COMPLETED) {
            def.turnInNpc()
                    .ifPresent(id -> lines.add(read("reported", component("npc", npc.apply(id)))));
        } else if (state() != QuestState.COMPLETING) {
            list.focus()
                    .ifPresentOrElse(
                            s -> {
                                lines.add(
                                        read(
                                                state() == QuestState.AVAILABLE
                                                        ? def.mode() == ObjectiveMode.ALL
                                                                        && list.steps().size() > 1
                                                                ? "among"
                                                                : "first"
                                                        : !s.objective().tracked()
                                                                ? "prepare"
                                                                : "now"));
                                var goal = read("focus", component("text", text(s)));
                                if (MenuLore.tidy(List.of(goal)).size() > 4) {
                                    lines.add(read("expanded"));
                                } else lines.add(goal);
                                if (state() != QuestState.AVAILABLE
                                        && (s.objective().count() > 1
                                                || !s.objective().tracked())) {
                                    lines.add(quantity(s));
                                    if (s.objective().count() > 1) lines.add(bar(s));
                                }
                                if (state() != QuestState.AVAILABLE && !s.objective().tracked())
                                    lines.add(afterGathering());
                            },
                            () -> lines.add(report()));
        }
        cost().ifPresent(lines::add);
        if (!rewards.isEmpty()) {
            var summary = read("reward", component("amount", rewards.getFirst()));
            int shown = 1;
            for (; shown < rewards.size(); shown++) {
                var next = summary.append(read("dot")).append(rewards.get(shown));
                if (MenuLore.tidy(
                                        List.of(
                                                next.append(
                                                        read(
                                                                "more",
                                                                unparsed(
                                                                        "count",
                                                                        Integer.toString(
                                                                                rewards.size()
                                                                                        - shown))))))
                                .size()
                        > 1) break;
                summary = next;
            }
            if (shown < rewards.size())
                summary =
                        summary.append(
                                read(
                                        "more",
                                        unparsed(
                                                "count",
                                                Integer.toString(rewards.size() - shown))));
            lines.add(Component.empty());
            lines.add(summary);
        }
        lines.add(Component.empty());
        lines.add(controls());
        if (abandonable()) lines.add(read("abandon"));
        return MenuLore.tidy(lines);
    }

    /** Each entry is one paragraph; the reader keeps its heading with the instructions. */
    List<Component> conditions() {
        var paragraphs = new ArrayList<Component>();
        boolean preview = state() == QuestState.AVAILABLE;
        boolean archive = state() == QuestState.COMPLETED;
        Component heading = header();
        if (!local && !archive) heading = below(heading, read("away"));
        if (preview && def.startNpc() != null) heading = below(heading, goToStart());
        if (state() == QuestState.READY) heading = below(heading, report());
        if (cost().isPresent()) heading = below(heading, cost().get());
        paragraphs.add(below(heading, order()));
        for (Step s : list.steps()) {
            String style =
                    archive || (!preview && s.done())
                            ? "checked"
                            : s.current() ? "current" : "step";
            boolean highlight = style.equals("current");
            Component paragraph =
                    read(
                            style,
                            unparsed("number", Integer.toString(s.number())),
                            component("text", highlight ? highlight(text(s)) : text(s)));
            boolean delivery = !s.objective().tracked();
            boolean showCount =
                    !s.done() && s.objective().count() > 1 && (!preview || s.value() > 0);
            if (!archive && (delivery || showCount)) {
                paragraph = below(paragraph, highlight ? highlight(quantity(s)) : quantity(s));
            }
            boolean pendingBranch = s.objective().key().equals("interlude") && !s.current();
            if (!archive && !pendingBranch && (delivery || !s.done())) {
                for (var tip : QuestGuidance.tips(msg, data, def, s.objective()))
                    paragraph = below(paragraph, highlight ? highlight(tip) : tip);
            }
            paragraphs.add(paragraph);
            paragraphs.add(Component.empty());
        }
        if (!archive && state() != QuestState.READY && state() != QuestState.COMPLETING) {
            paragraphs.add(below(read("finish"), report()));
        }
        if (!rewards.isEmpty()) {
            var section = read("rewards");
            for (var row : QuestRewards.rows(msg, rewards)) section = below(section, row);
            if (QuestGuidance.starter(def)) section = below(section, read("starter"));
            if (!def.rewards().hints().isEmpty()) {
                long fallback = data.single(BoardRules.TYPE).hintFallbackGold();
                if (fallback > 0)
                    section =
                            below(
                                    section,
                                    read(
                                            "hint_gold",
                                            unparsed("amount", QuestRewards.number(fallback))));
            }
            paragraphs.add(section);
        }
        return List.copyOf(paragraphs);
    }

    private static Component highlight(Component part) {
        if (part.font() != null) return part;
        return part.color(NamedTextColor.WHITE)
                .children(part.children().stream().map(QuestDisplay::highlight).toList());
    }

    private static Component below(Component paragraph, Component next) {
        return paragraph.append(Component.newline()).append(next);
    }
}
