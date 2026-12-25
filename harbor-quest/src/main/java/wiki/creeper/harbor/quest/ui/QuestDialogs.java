package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.BoardRules;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestLines;
import wiki.creeper.harbor.quest.service.QuestServices;
import wiki.creeper.harbor.quest.service.TaleStories;

/**
 * Quest screens (docs 20 6.4 quest list): the /퀘스트 목록 Dialog (in progress, available, completed),
 * details (track, abandon), quest:list in NPC dialogs, accept offers, the board. Screens use only
 * the Core Dialog wrapper.
 */
public final class QuestDialogs {

    private final HarborApi api;
    private final QuestServices q;
    private final BoardDialogs board;

    public QuestDialogs(HarborApi api, QuestServices q) {
        this.api = api;
        this.q = q;
        this.board = new BoardDialogs(api, q, this);
    }

    private MessageService msg() {
        return api.messages();
    }

    private QuestEngine engine() {
        return q.engine();
    }

    // ------------------------------------------------------------------ /퀘스트

    public void journal(Player player) {
        HarborPlayer hp = api.players().get(player);
        List<QuestDef> active = new ArrayList<>();
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (Map.Entry<QuestDef, QuestEntry> e : q.open(hp)) {
            active.add(e.getKey());
            choices.add(
                    new Dialogs.Choice(
                            label(
                                    e.getKey(),
                                    engine().visibleState(
                                                    player, e.getKey(), e.getValue().state())),
                            Component.text(e.getKey().type().key())));
        }
        int tabs = choices.size();
        choices.add(
                new Dialogs.Choice(msg().get("quest.journal.tab_available"), Component.empty()));
        choices.add(
                new Dialogs.Choice(msg().get("quest.journal.tab_completed"), Component.empty()));
        List<Component> body = new ArrayList<>();
        body.add(
                msg().get(
                                active.isEmpty() ? "quest.journal.empty" : "quest.journal.header",
                                Placeholder.unparsed("count", String.valueOf(active.size()))));
        ChoiceMenu.show(
                api,
                ChoiceMenu.Theme.JOURNAL,
                player,
                msg().get("quest.journal.title"),
                body,
                choices,
                index -> {
                    if (index < tabs) {
                        detail(player, active.get(index));
                    } else if (index == tabs) {
                        list(player, QuestState.AVAILABLE);
                    } else {
                        list(player, QuestState.COMPLETED);
                    }
                });
    }

    /** Available and completed lists (excluding board requests, up to 20). */
    void list(Player player, QuestState state) {
        HarborPlayer hp = api.players().get(player);
        List<QuestDef> found = new ArrayList<>();
        for (QuestDef def : engine().defs()) {
            if (def.type().board()
                    || (def.type() == QuestType.HIDDEN && state == QuestState.AVAILABLE)) {
                continue;
            }
            if (engine().avail(hp, def).state() == state) {
                found.add(def);
            }
        }
        if (state == QuestState.AVAILABLE)
            found.sort(wiki.creeper.harbor.quest.service.Lessons.ORDER);
        else found.sort(java.util.Comparator.comparing(d -> d.id().id()));
        List<QuestDef> shown = found.subList(0, Math.min(20, found.size()));
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (QuestDef d : shown) {
            Component where =
                    d.startNpc() == null
                            ? Component.empty()
                            : api.messages()
                                    .get(
                                            "quest.journal.start_npc",
                                            Placeholder.component(
                                                    "npc", q.npcName(player, d.startNpc())));
            choices.add(new Dialogs.Choice(Component.text(d.name()), where));
        }
        choices.add(new Dialogs.Choice(msg().get("quest.dialog.back"), Component.empty()));
        ChoiceMenu.show(
                api,
                state == QuestState.AVAILABLE
                        ? ChoiceMenu.Theme.AVAILABLE
                        : ChoiceMenu.Theme.COMPLETED,
                player,
                msg().get(
                                state == QuestState.AVAILABLE
                                        ? "quest.journal.tab_available"
                                        : "quest.journal.tab_completed"),
                List.of(
                        msg().get(
                                        shown.isEmpty()
                                                ? "quest.journal.none"
                                                : "quest.journal.list_hint")),
                choices,
                index -> {
                    if (index < shown.size()) {
                        info(
                                player,
                                shown.get(index),
                                state == QuestState.COMPLETED,
                                () -> list(player, state));
                    } else {
                        journal(player);
                    }
                });
    }

    /** Details of a quest in progress: objective progress, rewards, track and abandon. */
    public void detail(Player player, QuestDef def) {
        HarborPlayer hp = api.players().get(player);
        Optional<QuestEntry> entry = hp.get(QuestEngine.COMPONENT).entry(def.id());
        List<Component> body = describe(player, def, entry.map(QuestEntry::progress));
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (engine().runsHere(def)) {
            choices.add(new Dialogs.Choice(msg().get("quest.dialog.track"), Component.empty()));
            actions.add(() -> engine().track(player, def.id()));
            if (entry.isPresent()
                    && entry.get().state() == QuestState.READY
                    && def.turnInNpc().isEmpty()) {
                choices.add(
                        new Dialogs.Choice(msg().get("quest.dialog.turn_in"), Component.empty()));
                actions.add(
                        () -> {
                            var _ = engine().turnIn(player, def.id());
                        });
            }
            if (def.abandonable() && !def.main()) {
                choices.add(
                        new Dialogs.Choice(
                                msg().get("quest.dialog.abandon"),
                                msg().get("quest.dialog.abandon_hint")));
                actions.add(() -> confirmAbandon(player, def));
            }
        }
        choices.add(new Dialogs.Choice(msg().get("quest.dialog.back"), Component.empty()));
        actions.add(() -> journal(player));
        var counts = engine().visibleCounts(player, def, entry.map(QuestEntry::progress));
        long total = 0, done = 0;
        String objective = "";
        for (Objective o : def.objectives()) {
            int current = Math.clamp(counts.getOrDefault(o.key(), 0), 0, Math.max(0, o.count()));
            total += o.count();
            done += current;
            if (current < o.count() && objective.isEmpty())
                objective =
                        engine().objectiveText(player, def, o) + "  " + current + " / " + o.count();
        }
        ChoiceMenu.show(
                api,
                ChoiceMenu.Theme.DETAIL,
                player,
                Component.text(def.name()),
                body,
                choices,
                i -> actions.get(i).run(),
                objective,
                total > 0 ? (double) done / total : 0);
    }

    void confirmAbandon(Player player, QuestDef def) {
        api.dialogs()
                .confirm(
                        player,
                        msg().get("quest.dialog.abandon"),
                        List.of(
                                msg().get(
                                                "quest.dialog.abandon_confirm",
                                                Placeholder.unparsed("name", def.name()))),
                        msg().get("quest.dialog.yes"),
                        msg().get("quest.dialog.no"),
                        ok -> {
                            if (ok) {
                                var _ = engine().abandon(player, def.id());
                            }
                        });
    }

    /**
     * View only (completed and available lists). Completed quests are shown with all objectives
     * filled (progress records are cleared on completion).
     */
    private void info(Player player, QuestDef def, boolean completed, Runnable back) {
        ChoiceMenu.show(
                api,
                completed ? ChoiceMenu.Theme.ARCHIVE : ChoiceMenu.Theme.PREVIEW,
                player,
                Component.text(def.name()),
                describe(player, def, Optional.empty(), completed),
                List.of(new Dialogs.Choice(msg().get("quest.dialog.back"), Component.empty())),
                i -> back.run());
    }

    // ------------------------------------------------------------------ NPC (quest:list)

    /**
     * "Requests · stories" in NPC dialogs: ready to turn in → available → in progress → week
     * locked. If this NPC is the collection request NPC, also shows the collection request board.
     *
     * @return true if there was something to show
     */
    public boolean npcList(Player player, NpcId npc) {
        HarborPlayer hp = api.players().get(player);
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (QuestDef def : engine().defs()) {
            boolean starts = npc.equals(def.startNpc());
            boolean ends = def.turnInNpc().map(npc::equals).orElse(false);
            // Keep board offers on the board. An accepted delivery can be selected
            // explicitly here to see which items are missing without blocking dialogue.
            if (def.type().board() && (!ends || !engine().runsHere(def))) continue;
            QuestEngine.Avail avail = engine().avail(hp, def);
            if (def.type().board() && avail.state() != QuestState.READY) continue;
            switch (engine().visibleState(player, def, avail.state())) {
                case READY -> {
                    if (ends) {
                        choices.add(
                                new Dialogs.Choice(
                                        msg().get(
                                                        "quest.npc.turn_in",
                                                        Placeholder.unparsed("name", def.name())),
                                        Component.empty()));
                        actions.add(() -> npcProgress(player, def, npc, true));
                    }
                }
                case AVAILABLE -> {
                    if (starts) {
                        choices.add(
                                new Dialogs.Choice(
                                        msg().get(
                                                        def.main()
                                                                ? "quest.npc.offer_main"
                                                                : "quest.npc.offer",
                                                        Placeholder.unparsed("name", def.name())),
                                        Component.empty()));
                        actions.add(() -> offer(player, def, npc));
                    }
                }
                case ACTIVE -> {
                    if (starts || ends || involves(def, npc)) {
                        choices.add(
                                new Dialogs.Choice(
                                        msg().get(
                                                        "quest.npc.active",
                                                        Placeholder.unparsed("name", def.name())),
                                        Component.empty()));
                        actions.add(() -> npcProgress(player, def, npc, false));
                    }
                }
                case LOCKED -> {
                    if (starts && avail.lockedWeek() > 0 && def.type() != QuestType.HIDDEN) {
                        choices.add(
                                new Dialogs.Choice(
                                        msg().get(
                                                        "quest.npc.week_locked",
                                                        Placeholder.unparsed("name", def.name()),
                                                        Placeholder.unparsed(
                                                                "week",
                                                                String.valueOf(avail.lockedWeek())),
                                                        Placeholder.unparsed(
                                                                "days",
                                                                String.valueOf(
                                                                        engine().daysUntilWeek(
                                                                                        avail
                                                                                                .lockedWeek())))),
                                        Component.empty()));
                        actions.add(() -> engine().explainLocked(player, def, avail));
                    }
                }
                default -> {}
            }
        }
        BoardRules rules = engine().boardRules();
        if (npc.equals(rules.collectNpc())) {
            choices.add(new Dialogs.Choice(msg().get("quest.board.collect"), Component.empty()));
            actions.add(() -> board(player, QuestType.COLLECT));
        }
        if (choices.isEmpty()) {
            return false;
        }
        var dialogs = q.npcDialogs();
        choices.add(new Dialogs.Choice(msg().get("quest.dialog.back"), Component.empty()));
        actions.add(() -> dialogs.open(player, npc));
        dialogs.present(
                player,
                npc,
                new Speech(
                        DialogStyle.DIALOG,
                        msg().get("npc.dialog.option.quests"),
                        List.of(),
                        choices.stream()
                                .map(c -> new SpeechChoice(c.label(), c.tooltip()))
                                .toList()),
                i -> {
                    if (i >= 0 && i < actions.size()) actions.get(i).run();
                });
        return true;
    }

    /** Keep NPC progress and hand-in actions in the same conversation as the offer. */
    public void npcProgress(Player player, QuestDef def, NpcId npc, boolean ready) {
        var snapshot = engine().data(player.getUniqueId()).entry(def.id());
        if (snapshot.isEmpty()) return;
        List<Component> summary = new ArrayList<>();
        appendDetails(player, def, snapshot.map(QuestEntry::progress), false, summary);
        var actions = new ArrayList<SpeechChoice>();
        actions.add(
                SpeechChoice.of(msg().get(ready ? "quest.dialog.turn_in" : "quest.dialog.track")));
        boolean abandon = !ready && !def.main() && def.abandonable();
        if (abandon) actions.add(SpeechChoice.of(msg().get("quest.dialog.abandon")));
        actions.add(SpeechChoice.of(msg().get("quest.dialog.back")));
        q.npcDialogs()
                .present(
                        player,
                        npc,
                        new Speech(
                                DialogStyle.HOLOGRAM,
                                Component.text(def.name()),
                                List.of(
                                        Component.join(
                                                net.kyori.adventure.text.JoinConfiguration
                                                        .newlines(),
                                                summary)),
                                actions),
                        i -> {
                            if (i < 0
                                    || engine().def(def.id()).filter(def::equals).isEmpty()
                                    || !engine().runsHere(def)) return;
                            if (i == actions.size() - 1) {
                                npcList(player, npc);
                                return;
                            }
                            var now = engine().data(player.getUniqueId()).entry(def.id());
                            if (now.isEmpty()
                                    || !now.get()
                                            .progress()
                                            .snap()
                                            .equals(snapshot.get().progress().snap())) return;
                            if (i == 0
                                    && ready
                                    && now.get().state() == QuestState.READY
                                    && def.turnInNpc().filter(npc::equals).isPresent()) {
                                var _ = engine().turnIn(player, def.id());
                            } else if (i == 0 && !ready) engine().track(player, def.id());
                            else if (i == 1 && abandon) confirmAbandon(player, def);
                        });
    }

    private static boolean involves(QuestDef def, NpcId npc) {
        for (Objective o : def.objectives()) {
            if (QuestEngine.npcOf(def, o).map(npc::equals).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    /** Accept offer: shows the description, objectives and rewards and asks for acceptance. */
    public void offer(Player player, QuestDef def) {
        offer(player, def, null, ok -> {});
    }

    /** NPCs introduce the request in the world. The last screen only confirms the transaction. */
    public void offer(Player player, QuestDef def, @Nullable NpcId npc) {
        offer(player, def, npc, ok -> {});
    }

    public void offer(Player player, QuestDef def, Consumer<Boolean> result) {
        offer(player, def, null, result);
    }

    public void offer(Player player, QuestDef def, @Nullable NpcId npc, Consumer<Boolean> result) {
        if (npc != null) {
            speakOffer(player, def, npc, DialogStyle.HOLOGRAM, result);
            return;
        }
        api.dialogs()
                .confirm(
                        player,
                        Component.text(def.name()),
                        describe(player, def, Optional.empty()),
                        msg().get("quest.dialog.accept"),
                        msg().get("quest.dialog.decline"),
                        ok -> {
                            if (!ok) {
                                result.accept(false);
                                return;
                            }
                            var _ = engine().accept(player, def.id()).thenAccept(result);
                        });
    }

    private void speakOffer(
            Player player, QuestDef def, NpcId npc, DialogStyle style, Consumer<Boolean> result) {
        var dialogs = q.npcDialogs();
        List<Component> pages = TaleStories.offer(engine(), player, def);
        if (pages.isEmpty()) {
            confirmOffer(player, def, npc, result);
            return;
        }
        dialogs.present(
                player,
                npc,
                new Speech(
                        style,
                        null,
                        pages,
                        List.of(
                                SpeechChoice.of(
                                        msg().get(
                                                        msg().has("world_speech.review")
                                                                ? "world_speech.review"
                                                                : "quest.dialog.objectives")))),
                i -> {
                    if (i == 0 && current(player, def)) confirmOffer(player, def, npc, result);
                    else result.accept(false);
                });
    }

    private boolean current(Player player, QuestDef def) {
        return player.isOnline()
                && !player.isDead()
                && !api.players().frozen(player.getUniqueId())
                && engine().def(def.id()).filter(def::equals).isPresent()
                && engine().state(player.getUniqueId(), def.id()) == QuestState.AVAILABLE;
    }

    private void confirmOffer(Player player, QuestDef def, NpcId npc, Consumer<Boolean> result) {
        List<Component> summary = new ArrayList<>();
        if (QuestLines.tale(def) && !def.description().isEmpty()) {
            summary.add(QuestLines.aside(Component.text(def.description().getFirst())));
        }
        appendDetails(player, def, Optional.empty(), false, summary);
        q.npcDialogs()
                .present(
                        player,
                        npc,
                        new Speech(
                                DialogStyle.DIALOG,
                                Component.text(def.name()),
                                List.of(
                                        Component.join(
                                                net.kyori.adventure.text.JoinConfiguration
                                                        .newlines(),
                                                summary)),
                                List.of(
                                        SpeechChoice.of(msg().get("quest.dialog.accept")),
                                        SpeechChoice.of(msg().get("quest.dialog.decline")))),
                        i -> {
                            if (i != 0 || !current(player, def)) {
                                result.accept(false);
                                return;
                            }
                            var _ = engine().accept(player, def.id()).thenAccept(result);
                        });
    }

    // ------------------------------------------------------------------ Board

    /** Board home screen: daily and weekly. */
    public void boardRoot(Player player) {
        board.boardRoot(player);
    }

    /** Board candidates (drawn on the first open after a reset). */
    public void board(Player player, QuestType kind) {
        board.board(player, kind);
    }

    // ------------------------------------------------------------------ Body

    List<Component> describe(Player player, QuestDef def, Optional<Progress> progress) {
        return describe(player, def, progress, false);
    }

    /**
     * Description, objective (progress) and reward lines. If completed, all objectives are drawn as
     * filled.
     */
    List<Component> describe(
            Player player, QuestDef def, Optional<Progress> progress, boolean completed) {
        List<Component> body = new ArrayList<>();
        for (String line : TaleStories.description(engine(), player, def)) {
            body.add(
                    msg().get(
                                    "quest.dialog.description",
                                    Placeholder.component(
                                            "text",
                                            ClickHints.decorate(
                                                    net.kyori.adventure.text.Component.text(
                                                            line)))));
        }
        appendDetails(player, def, progress, completed, body);
        return body;
    }

    private void appendDetails(
            Player player,
            QuestDef def,
            Optional<Progress> progress,
            boolean completed,
            List<Component> body) {
        body.add(msg().get("quest.dialog.objectives"));
        var values =
                completed
                        ? java.util.Map.<String, Integer>of()
                        : engine().visibleCounts(player, def, progress);
        for (Objective o : def.objectives()) {
            int value = completed ? o.count() : values.getOrDefault(o.key(), 0);
            boolean done = value >= o.count();
            body.add(
                    msg().get(
                                    done ? "quest.dialog.objective_done" : "quest.dialog.objective",
                                    Placeholder.unparsed(
                                            "text", engine().objectiveText(player, def, o)),
                                    Placeholder.unparsed("value", String.valueOf(value)),
                                    Placeholder.unparsed("count", String.valueOf(o.count()))));
        }
        Progress.Snapshot snap =
                progress.map(Progress::snap)
                        .orElseGet(() -> q.preview(api.players().get(player), def));
        body.add(
                msg().get(
                                "quest.dialog.rewards",
                                Placeholder.unparsed("money", String.valueOf(snap.gold())),
                                Placeholder.unparsed("mulbineul", String.valueOf(snap.mulbineul())),
                                Placeholder.unparsed("exp", String.valueOf(snap.exp())),
                                Placeholder.unparsed(
                                        "reputation", String.valueOf(snap.reputation()))));
        for (var bonus : def.rewards().affinity()) {
            body.add(
                    msg().get(
                                    "npc.dialog.affinity_hud",
                                    Placeholder.component("name", q.npcName(player, bonus.npc())),
                                    Placeholder.unparsed("amount", String.valueOf(bonus.value()))));
        }
        if (!def.rewards().items().isEmpty()
                || !def.rewards().furniture().isEmpty()
                || def.rewards().title() != null
                || def.rewards().chronicle() != null) {
            body.add(msg().get("quest.dialog.rewards_extra"));
        }
    }

    private Component label(QuestDef def, QuestState state) {
        String key =
                switch (state) {
                    case READY -> "quest.journal.ready";
                    case COMPLETING -> "quest.journal.completing";
                    default -> def.main() ? "quest.journal.main" : "quest.journal.active";
                };
        return msg().get(key, Placeholder.unparsed("name", def.name()));
    }
}
