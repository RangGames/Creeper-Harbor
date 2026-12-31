package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.BoardRules;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestExchange;
import wiki.creeper.harbor.quest.service.QuestLines;
import wiki.creeper.harbor.quest.service.QuestServices;
import wiki.creeper.harbor.quest.service.TaleStories;
import wiki.creeper.harbor.quest.ui.QuestReader.Action;

/** Quest details, NPC dialogs, offers and board actions. */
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
        new QuestBook(api, q, this).open(player);
    }

    /** Details of a quest in progress: objective progress, rewards, track and abandon. */
    public void detail(Player player, QuestDef def) {
        detail(player, def, () -> journal(player));
    }

    void detail(Player player, QuestDef def, Runnable back) {
        read(player, def, false, back);
    }

    private void read(Player player, QuestDef def, boolean story, Runnable back) {
        if (!player.isOnline() || player.isDead() || api.players().frozen(player.getUniqueId()))
            return;
        if (engine().def(def.id()).filter(def::equals).isEmpty()) {
            back.run();
            return;
        }
        var state = engine().avail(api.players().get(player), def).state();
        if (!state.open() && state != QuestState.AVAILABLE && state != QuestState.COMPLETED) {
            back.run();
            return;
        }
        var display = QuestDisplay.capture(api, q, player, def, state);
        var history = TaleStories.journal(engine(), player, def, state);
        boolean reading = story && !history.isEmpty();
        List<Action> actions = new ArrayList<>();
        if (!history.isEmpty()) {
            String tab =
                    reading
                            ? "conditions"
                            : def.type().board()
                                    ? "request"
                                    : state == QuestState.AVAILABLE ? "preview" : "dialogue";
            actions.add(
                    new Action(
                            msg().get("quest.read." + tab),
                            () -> read(player, def, !reading, back)));
        }
        if (reading && def.startNpc() != null) {
            QuestExchange.read(engine(), def)
                    .question(def.startNpc())
                    .ifPresent(
                            question ->
                                    actions.add(
                                            new Action(
                                                    msg().get("quest.read.ask"),
                                                    question.label(),
                                                    () -> followUp(player, def, question, back))));
        }
        if (!reading && display.local() && state.open() && state != QuestState.COMPLETING) {
            var entry = engine().data(player.getUniqueId()).entry(def.id());
            if (entry.isPresent()) {
                if (display.list().canReportHere(def)) {
                    actions.add(
                            new Action(
                                    msg().get("quest.dialog.turn_in"),
                                    () -> {
                                        if (!unchanged(player, def, entry.get())) return;
                                        if (engine().visibleState(player, def, state)
                                                != QuestState.READY) {
                                            detail(player, def, back);
                                            return;
                                        }
                                        var _ = engine().turnIn(player, def.id());
                                    }));
                } else {
                    actions.add(
                            new Action(
                                    msg().get("quest.dialog.track"),
                                    () -> {
                                        if (unchanged(player, def, entry.get()))
                                            engine().track(player, def.id());
                                    }));
                }
                if (display.abandonable()) {
                    actions.add(
                            new Action(
                                    msg().get("quest.dialog.abandon"),
                                    msg().get("quest.dialog.abandon_hint"),
                                    () -> {
                                        if (unchanged(player, def, entry.get()))
                                            confirmAbandon(player, def);
                                    }));
                }
            }
        }
        actions.add(new Action(msg().get("quest.read.list"), back));
        new QuestReader(
                        api,
                        player,
                        heading(def, display.title()),
                        reading ? history : display.conditions(),
                        actions)
                .open();
    }

    /** Optional context belongs on its own screen, separate from recorded choices. */
    private void followUp(
            Player player, QuestDef def, QuestExchange.Question question, Runnable back) {
        if (!player.isOnline() || player.isDead() || def.startNpc() == null) return;
        var body = new ArrayList<Component>();
        body.add(msg().get("quest.read.you", Placeholder.component("text", question.label())));
        body.add(
                msg().get(
                                "quest.read.speaker",
                                Placeholder.component("name", q.npcName(player, def.startNpc())))
                        .append(Component.newline())
                        .append(
                                Component.join(
                                        JoinConfiguration.separator(Component.space()),
                                        question.answer().stream()
                                                .map(ClickHints::decorate)
                                                .toList())));
        new QuestReader(
                        api,
                        player,
                        msg().get("quest.read.ask"),
                        body,
                        List.of(
                                new Action(
                                        msg().get("quest.read.back_story"),
                                        () -> read(player, def, true, back)),
                                new Action(msg().get("quest.read.list"), back)))
                .open();
    }

    private boolean unchanged(Player player, QuestDef def, QuestEntry entry) {
        return player.isOnline()
                && !player.isDead()
                && !api.players().frozen(player.getUniqueId())
                && engine().def(def.id()).filter(def::equals).isPresent()
                && engine().runsHere(def)
                && engine().data(player.getUniqueId())
                        .entry(def.id())
                        .filter(entry::equals)
                        .isPresent();
    }

    void confirmAbandon(Player player, QuestDef def) {
        var entry = engine().data(player.getUniqueId()).entry(def.id());
        if (entry.isEmpty()) return;
        api.dialogs()
                .afterRegistration()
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
                            if (ok && unchanged(player, def, entry.get())) {
                                var _ = engine().abandon(player, def.id());
                            }
                        });
    }

    /** Completed entries open on the player's dialogue, offers on their conditions. */
    void info(Player player, QuestDef def, boolean completed, Runnable back) {
        read(player, def, completed, back);
    }

    // ------------------------------------------------------------------ NPC (quest:list)

    /**
     * "Requests · stories" in NPC dialogs: ready to turn in → in progress → available → week
     * locked. If this NPC is the collection request NPC, also shows the collection request board.
     *
     * @return true if there was something to show
     */
    public boolean npcList(Player player, NpcId npc) {
        HarborPlayer hp = api.players().get(player);
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        record Option(int priority, Dialogs.Choice choice, Runnable action) {}
        List<Option> options = new ArrayList<>();
        for (QuestDef def : engine().defs()) {
            boolean starts = npc.equals(def.startNpc());
            boolean ends = def.turnInNpc().map(npc::equals).orElse(false);
            // Keep board offers on the board. An accepted delivery can be selected
            // explicitly here to see which items are missing without blocking dialogue.
            if (def.type().board() && (!ends || !engine().runsHere(def))) continue;
            QuestEngine.Avail avail = engine().avail(hp, def);
            if (def.type().board() && avail.state() != QuestState.READY) continue;
            var state = engine().visibleState(player, def, avail.state());
            switch (state) {
                case READY -> {
                    if (ends) {
                        options.add(
                                new Option(
                                        npcOrder(state),
                                        new Dialogs.Choice(
                                                msg().get(
                                                                "quest.npc.turn_in",
                                                                Placeholder.unparsed(
                                                                        "name",
                                                                        QuestBook.listName(def))),
                                                Component.empty()),
                                        () -> npcProgress(player, def, npc, true)));
                    }
                }
                case AVAILABLE -> {
                    if (starts) {
                        options.add(
                                new Option(
                                        npcOrder(state),
                                        new Dialogs.Choice(
                                                msg().get(
                                                                def.main()
                                                                        ? "quest.npc.offer_main"
                                                                        : "quest.npc.offer",
                                                                Placeholder.unparsed(
                                                                        "name",
                                                                        QuestBook.listName(def))),
                                                Component.empty()),
                                        () -> offer(player, def, npc)));
                    }
                }
                case ACTIVE -> {
                    if (starts || ends || involves(def, npc)) {
                        options.add(
                                new Option(
                                        npcOrder(state),
                                        new Dialogs.Choice(
                                                msg().get(
                                                                "quest.npc.active",
                                                                Placeholder.unparsed(
                                                                        "name",
                                                                        QuestBook.listName(def))),
                                                Component.empty()),
                                        () -> npcProgress(player, def, npc, false)));
                    }
                }
                case LOCKED -> {
                    if (starts && avail.lockedWeek() > 0 && def.type() != QuestType.HIDDEN) {
                        options.add(
                                new Option(
                                        npcOrder(state),
                                        new Dialogs.Choice(
                                                msg().get(
                                                                "quest.npc.week_locked",
                                                                Placeholder.unparsed(
                                                                        "name",
                                                                        QuestBook.listName(def)),
                                                                Placeholder.unparsed(
                                                                        "week",
                                                                        String.valueOf(
                                                                                avail
                                                                                        .lockedWeek())),
                                                                Placeholder.unparsed(
                                                                        "days",
                                                                        String.valueOf(
                                                                                engine().daysUntilWeek(
                                                                                                avail
                                                                                                        .lockedWeek())))),
                                                Component.empty()),
                                        () -> engine().explainLocked(player, def, avail)));
                    }
                }
                default -> {}
            }
        }
        options.sort(java.util.Comparator.comparingInt(Option::priority));
        for (var option : options) {
            choices.add(option.choice());
            actions.add(option.action());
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

    /** Keep NPC hints in speech and show the checklist in a separate dialog. */
    public void npcProgress(Player player, QuestDef def, NpcId npc, boolean ready) {
        var snapshot = engine().data(player.getUniqueId()).entry(def.id());
        if (snapshot.isEmpty()) return;
        if (!ready) {
            var hint =
                    QuestExchange.read(engine(), def)
                            .hint(npc, line -> RegionCoordinates.filter(api, player, line));
            if (hint.isPresent()) {
                q.npcDialogs()
                        .present(
                                player,
                                npc,
                                new Speech(
                                        DialogStyle.HOLOGRAM, null, hint.get(), List.of(review())),
                                i -> {
                                    if (i != 0
                                            || !player.isOnline()
                                            || player.isDead()
                                            || api.players().frozen(player.getUniqueId())
                                            || !engine().runsHere(def)
                                            || engine().def(def.id()).filter(def::equals).isEmpty()
                                            || !snapshot.equals(
                                                    engine().data(player.getUniqueId())
                                                            .entry(def.id()))) return;
                                    showProgress(player, def, npc, false, snapshot.get());
                                });
                return;
            }
        }
        showProgress(player, def, npc, ready, snapshot.get());
    }

    private void showProgress(
            Player player, QuestDef def, NpcId npc, boolean ready, QuestEntry entry) {
        var display = QuestDisplay.capture(api, q, player, def, entry.state());
        boolean handIn =
                ready
                        && display.state() == QuestState.READY
                        && def.turnInNpc().filter(npc::equals).isPresent();
        List<Action> actions = new ArrayList<>();
        actions.add(
                new Action(
                        msg().get(handIn ? "quest.dialog.turn_in" : "quest.dialog.track"),
                        () -> {
                            if (!atNpc(player, npc) || !unchanged(player, def, entry)) return;
                            if (!handIn) {
                                engine().track(player, def.id());
                            } else if (engine().visibleState(player, def, entry.state())
                                    != QuestState.READY) {
                                showProgress(player, def, npc, false, entry);
                            } else {
                                var _ = engine().turnIn(player, def.id());
                            }
                        }));
        if (!handIn && display.abandonable()) {
            actions.add(
                    new Action(
                            msg().get("quest.dialog.abandon"),
                            () -> {
                                if (atNpc(player, npc) && unchanged(player, def, entry))
                                    confirmAbandon(player, def);
                            }));
        }
        actions.add(
                new Action(
                        msg().get("quest.dialog.back"),
                        () -> {
                            if (atNpc(player, npc)) npcList(player, npc);
                        }));
        new QuestReader(api, player, heading(def, display.title()), display.conditions(), actions)
                .open();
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
            speakOffer(
                    player,
                    def,
                    npc,
                    result,
                    TaleStories.offer(engine(), player, def),
                    QuestExchange.read(engine(), def).question(npc));
            return;
        }
        var display = QuestDisplay.capture(api, q, player, def, QuestState.AVAILABLE);
        var body =
                new ArrayList<>(TaleStories.journal(engine(), player, def, QuestState.AVAILABLE));
        body.addAll(display.conditions());
        confirm(player, def, null, body, result);
    }

    private SpeechChoice review() {
        return SpeechChoice.of(
                msg().get(
                                msg().has("world_speech.review")
                                        ? "world_speech.review"
                                        : "quest.dialog.objectives"));
    }

    private void speakOffer(
            Player player,
            QuestDef def,
            NpcId npc,
            Consumer<Boolean> result,
            List<Component> pages,
            Optional<QuestExchange.Question> question) {
        if (pages.isEmpty()) {
            confirmOffer(player, def, npc, result);
            return;
        }
        var choices = new ArrayList<SpeechChoice>();
        question.ifPresent(line -> choices.add(SpeechChoice.of(line.label())));
        choices.add(review());
        q.npcDialogs()
                .present(
                        player,
                        npc,
                        new Speech(DialogStyle.HOLOGRAM, null, pages, choices),
                        i -> {
                            if (i < 0 || i >= choices.size() || !current(player, def)) {
                                result.accept(false);
                                return;
                            }
                            if (i == 0 && question.isPresent()) {
                                speakOffer(
                                        player,
                                        def,
                                        npc,
                                        result,
                                        question.get().answer(),
                                        Optional.empty());
                                return;
                            }
                            confirmOffer(player, def, npc, result);
                        });
    }

    static int npcOrder(QuestState state) {
        return switch (state) {
            case READY -> 0;
            case ACTIVE -> 1;
            case AVAILABLE -> 2;
            default -> 3;
        };
    }

    private boolean atNpc(Player player, NpcId npc) {
        return player.isOnline()
                && !player.isDead()
                && !api.players().frozen(player.getUniqueId())
                && q.npcs()
                        .isNear(
                                player,
                                npc,
                                engine().balance().number("npc.dialog.option_distance", 6));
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
            summary.add(
                    QuestLines.aside(
                            Component.text(
                                    TaleStories.visibleDescription(engine(), player, def)
                                            .getFirst())));
        }
        summary.addAll(
                QuestDisplay.capture(api, q, player, def, QuestState.AVAILABLE).conditions());
        confirm(player, def, npc, summary, result);
    }

    static Component heading(QuestDef def, Component title) {
        var icon =
                Component.text(
                                def.main() ? "\ue354" : "\ue355",
                                net.kyori.adventure.text.format.NamedTextColor.WHITE)
                        .font(net.kyori.adventure.key.Key.key("harbor:status"))
                        .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        return Component.textOfChildren(icon, Component.space(), title);
    }

    private void confirm(
            Player player,
            QuestDef def,
            @Nullable NpcId npc,
            List<Component> body,
            Consumer<Boolean> result) {
        var actions =
                List.of(
                        new Action(
                                msg().get("quest.dialog.accept"),
                                () -> {
                                    if ((npc != null && !atNpc(player, npc))
                                            || !current(player, def)
                                            || !engine().runsHere(def)) {
                                        result.accept(false);
                                        return;
                                    }
                                    var _ = engine().accept(player, def.id()).thenAccept(result);
                                }),
                        new Action(msg().get("quest.dialog.decline"), () -> result.accept(false)));
        new QuestReader(api, player, heading(def, Component.text(def.name())), body, actions)
                .open();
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
}
