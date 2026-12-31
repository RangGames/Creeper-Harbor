package wiki.creeper.harbor.npc.dialog;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.DialogAction;
import wiki.creeper.harbor.npc.api.DialogCondition;
import wiki.creeper.harbor.npc.api.DialogContext;
import wiki.creeper.harbor.npc.api.DialogEndReason;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.DialogSession;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.event.DialogEndEvent;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.DialogRef;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Button;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Choose;
import wiki.creeper.harbor.npc.dialog.ActiveSession.CloseButton;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Next;
import wiki.creeper.harbor.npc.dialog.present.Frame;
import wiki.creeper.harbor.npc.dialog.present.Presenters;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.DialogEval;

/**
 * Dialog engine (docs 20 5.4 interaction and dialog flow steps 4-6). Decides pages and buttons and
 * delegates the lower HUD to {@link Presenters}. Every button carries the session nonce so stale
 * screens and forged clicks are ignored. On click, checks session time and NPC distance,
 * re-evaluates choice conditions, then runs actions in order ({@link ActionRunner}). Main thread
 * only.
 */
public final class DialogManager implements DialogService, Listener {

    private final HarborApi api;
    private final Tasks tasks;
    private final NpcManager npcs;
    private final DialogRegistry registry;
    private final Presenters presenters;
    private final ActionRunner actions;
    private final Logger log;
    private final Map<UUID, ActiveSession> sessions = new HashMap<>();
    private long nonceSeq = System.nanoTime();

    public DialogManager(
            HarborApi api,
            Tasks tasks,
            NpcManager npcs,
            DialogRegistry registry,
            Presenters presenters,
            Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.npcs = npcs;
        this.registry = registry;
        this.presenters = presenters;
        this.actions = new ActionRunner(api, tasks, registry, log, this);
        this.log = log;
    }

    public void start() {
        // Expire sessions even when the client closed its screen with ESC.
        var _ = tasks.timer(600, 600, this::expireSessions);
        // Refresh non-modal displays and close distant conversations.
        int watch = balance().watchTicks();
        var _ = tasks.timer(watch, watch, this::watch);
    }

    /** Plugin shutdown: removes all speech bubbles. */
    public void shutdown() {
        for (ActiveSession s : List.copyOf(sessions.values())) {
            end(s, DialogEndReason.CLOSED);
        }
        presenters.shutdown();
    }

    NpcBalance balance() {
        return new NpcBalance(api.content().snapshot().single(Balance.TYPE));
    }

    Map<UUID, ActiveSession> sessions() {
        return sessions;
    }

    @Override
    public boolean open(Player player, NpcId npc) {
        Optional<DialogDef> def = dialogOf(npc);
        if (def.isEmpty()) {
            return false;
        }
        DialogContext entryCtx = new DialogContext(player, npc, def.get().id(), "");
        Optional<String> node = DialogEval.entry(def.get(), ref -> test(entryCtx, ref));
        if (node.isEmpty()) {
            return false;
        }
        begin(player, new ActiveSession(player.getUniqueId(), npc, def.get(), node.get(), false));
        return true;
    }

    @Override
    public boolean open(Player player, NpcId npc, String node) {
        return openNode(player, npc, node, false);
    }

    /** /harbor npc dialog: opens a node without the distance check (line review). */
    public boolean preview(Player player, NpcId npc, String node) {
        return openNode(player, npc, node, true);
    }

    private boolean openNode(Player player, NpcId npc, String node, boolean preview) {
        Optional<DialogDef> def = dialogOf(npc);
        if (def.isEmpty() || !def.get().nodes().containsKey(node)) {
            return false;
        }
        begin(player, new ActiveSession(player.getUniqueId(), npc, def.get(), node, preview));
        return true;
    }

    private Optional<DialogDef> dialogOf(NpcId npc) {
        return npcs.def(npc)
                .map(NpcDef::dialog)
                .flatMap(id -> api.content().snapshot().get(DialogDef.TYPE, id))
                .map(
                        tree ->
                                api.content()
                                                .snapshot()
                                                .get(
                                                        wiki.creeper.harbor.npc.content.ResidentDef
                                                                .TYPE,
                                                        npc.id())
                                                .isPresent()
                                        ? ResidentOptions.attach(tree)
                                        : tree);
    }

    private void begin(Player player, ActiveSession s) {
        ActiveSession previous = sessions.get(player.getUniqueId());
        if (previous != null) {
            end(previous, DialogEndReason.REPLACED);
            ActiveSession reopened = sessions.get(player.getUniqueId());
            if (reopened != null) {
                end(
                        reopened,
                        DialogEndReason
                                .REPLACED); // A session opened again while handling the previous
                // result
            }
        }
        // A new conversation also supersedes any short-lived reply or pending epilogue.
        presenters.clear(player, DialogStyle.HOLOGRAM);
        sessions.put(player.getUniqueId(), s);
        render(player, s);
    }

    /** Air and block clicks are only captured during a real, non-modal conversation. */
    public Optional<NpcId> speaking(Player player) {
        ActiveSession s = sessions.get(player.getUniqueId());
        return s == null ? Optional.empty() : Optional.of(s.npc);
    }

    public boolean advance(Player player, NpcId npc) {
        ActiveSession s = sessions.get(player.getUniqueId());
        if (s == null || !s.npc.equals(npc)) return false;
        if (s.busy || expired(player, s)) return true;
        if (presenters.confirm(player) && sessions.get(s.player) == s)
            s.touch(Instant.now(), balance().dialogTimeoutSeconds());
        return true;
    }

    public void scroll(Player player, int delta) {
        ActiveSession s = sessions.get(player.getUniqueId());
        if (s == null || s.busy || expired(player, s)) return;
        if (presenters.scroll(player, delta))
            s.touch(Instant.now(), balance().dialogTimeoutSeconds());
        else if (delta < 0 && s.speech != null && s.page > 0)
            onClick(player, s.nonce, new ActiveSession.Previous());
    }

    public void moved(Player p) {
        ActiveSession s = sessions.get(p.getUniqueId());
        if (s == null || !s.tutorial()) dismiss(p);
    }

    public boolean dismiss(Player p) {
        ActiveSession s = sessions.get(p.getUniqueId());
        if (s != null) {
            if (!s.busy) {
                presenters.clear(p, DialogStyle.HOLOGRAM);
                end(s, DialogEndReason.CLOSED);
            }
            return true;
        }
        if (!presenters.needsRefresh(p.getUniqueId())) return false;
        presenters.clear(p, DialogStyle.HOLOGRAM);
        return true;
    }

    @Override
    public void close(Player player) {
        ActiveSession s = sessions.get(player.getUniqueId());
        if (s != null) {
            end(s, DialogEndReason.CLOSED);
        }
        presenters.clear(player, DialogStyle.HOLOGRAM);
        player.closeDialog();
    }

    @Override
    public Optional<DialogSession> session(Player player) {
        ActiveSession s = sessions.get(player.getUniqueId());
        return s == null
                ? Optional.empty()
                : Optional.of(new DialogSession(s.npc, s.dialogId(), s.node, s.page, s.openedAt));
    }

    @Override
    public boolean hasSessionWith(NpcId npc) {
        Duration timeout = Duration.ofSeconds(balance().dialogTimeoutSeconds());
        Instant now = Instant.now();
        return sessions.values().stream()
                .anyMatch(s -> s.npc.equals(npc) && s.shownAt.plus(timeout).isAfter(now));
    }

    @Override
    public void registerAction(Plugin owner, String key, DialogAction action) {
        registry.action(owner, key, action);
    }

    @Override
    public void registerCondition(Plugin owner, String key, DialogCondition condition) {
        registry.condition(owner, key, condition);
    }

    /**
     * NPC quick click: runs one registered action outside a dialog (no session). Quest work for
     * this NPC (quest:pending, when registered) opens the dialog instead.
     *
     * @return false if the dialog should open instead
     */
    public boolean quick(Player player, NpcId npc, String key) {
        Optional<wiki.creeper.harbor.npc.api.DialogAction> action = registry.action(key);
        if (action.isEmpty()) {
            return false;
        }
        HarborId dialog =
                npcs.def(npc).map(wiki.creeper.harbor.npc.content.NpcDef::dialog).orElse(npc.id());
        DialogContext ctx =
                new DialogContext(player, npc, dialog == null ? npc.id() : dialog, "click");
        Optional<wiki.creeper.harbor.npc.api.DialogCondition> pending =
                registry.condition("quest:pending");
        if (pending.isPresent()
                && pending.get().test(ctx, wiki.creeper.harbor.npc.api.DialogArgs.EMPTY)) {
            return false;
        }
        ActionResult result;
        try {
            result = action.get().run(ctx, wiki.creeper.harbor.npc.api.DialogArgs.EMPTY);
        } catch (RuntimeException e) {
            this.log.error("NPC 바로 열기 액션 {} 실행 오류", key, e);
            result = ActionResult.failMessage("npc.dialog.error");
        }
        quickResult(player, result);
        return true;
    }

    private void quickResult(Player player, ActionResult result) {
        switch (result) {
            case ActionResult.Fail(String node, String msgKey) -> {
                if (msgKey != null) {
                    api.messages().send(player, msgKey);
                }
            }
            case ActionResult.Async(var future) -> {
                var _ =
                        future.thenAcceptAsync(
                                r -> {
                                    if (player.isOnline() && r != null) {
                                        quickResult(player, r);
                                    }
                                },
                                tasks.main());
            }
            default -> {}
        }
    }

    @Override
    public boolean hasAction(String key) {
        return registry.hasAction(key);
    }

    @Override
    public boolean hasCondition(String key) {
        return registry.hasCondition(key);
    }

    @Override
    public DialogStyle styleOf(NpcId npc) {
        Optional<NpcDef> def = npcs.def(npc);
        if (def.isPresent()) {
            DialogStyle style = def.get().dialogStyle();
            if (style != null) {
                return style;
            }
        }
        return balance().defaultStyle();
    }

    @Override
    public void present(Player player, NpcId npc, Speech speech, IntConsumer onChoice) {
        begin(player, new ActiveSession(player.getUniqueId(), npc, speech, onChoice));
    }

    @Override
    public void say(Player player, NpcId npc, Component line, @Nullable DialogStyle style) {
        presenters.say(
                player,
                npc,
                npcs.displayName(player, npc),
                line,
                style == null ? styleOf(npc) : style);
    }

    @Override
    public void sayWithChat(Player player, NpcId npc, Component line, Component transcript) {
        say(player, npc, line, DialogStyle.HOLOGRAM);
    }

    /** A single condition. Unregistered keys are false (hide the choice). */
    boolean test(DialogContext ctx, DialogRef ref) {
        return actions.test(ctx, ref);
    }

    void render(Player player, ActiveSession s) {
        DialogDef def = s.def;
        if (def == null) {
            renderSpeech(player, s);
            return;
        }
        DialogDef.Node node = def.nodes().get(s.node);
        if (node == null) {
            end(s, DialogEndReason.CLOSED);
            return;
        }
        s.page = DialogEval.clampPage(node, s.page);
        DialogContext ctx = context(player, s);
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        if (!DialogEval.optionsOnPage(node, s.page)) {
            choices.add(choice("npc.dialog.next", null));
            buttons.add(new Next());
        } else {
            for (int i = 0; i < node.options().size(); i++) {
                DialogDef.Option option = node.options().get(i);
                if (actions.available(ctx, option)) {
                    choices.add(choice(option.label(), option.tooltip()));
                    buttons.add(new Choose(i));
                }
            }
            if (buttons.isEmpty()) {
                choices.add(choice("npc.dialog.close", null));
                buttons.add(new CloseButton());
            }
        }
        show(
                player,
                s,
                SpeechPage.tree(api, player, npcs, s, node, choices, buttons),
                node.autoSeconds());
    }

    private void renderSpeech(Player player, ActiveSession s) {
        Speech speech = s.speech;
        if (speech == null) {
            end(s, DialogEndReason.CLOSED);
            return;
        }
        var page = SpeechPage.of(api, player, npcs, s, speech);
        show(player, s, page, 0);
    }

    private void show(Player player, ActiveSession s, SpeechPage page, double autoSeconds) {
        // Keep the existing non-modal session semantics regardless of legacy content style.
        DialogStyle style = DialogStyle.HOLOGRAM;
        List<Button> buttons = page.buttons();
        s.cancelAuto();
        long nonce = ++nonceSeq;
        s.nonce = nonce;
        s.shownAt = Instant.now();
        s.style = style;
        s.buttons = List.copyOf(buttons);
        boolean nextOnly = buttons.size() == 1 && buttons.getFirst() instanceof Next;
        Frame frame =
                new Frame(
                        s.npc,
                        page.title(),
                        page.body(),
                        page.choices(),
                        nextOnly,
                        buttons.size() == 1 && buttons.getFirst() instanceof CloseButton,
                        autoSeconds,
                        index -> {
                            if (index >= 0 && index < buttons.size()) {
                                onClick(player, nonce, buttons.get(index));
                            }
                        });
        presenters.show(player, frame, s.speech, s.page);
    }

    private Dialogs.Choice choice(String label, @Nullable String tooltip) {
        return new Dialogs.Choice(
                api.messages().get(label),
                tooltip == null ? Component.empty() : api.messages().get(tooltip));
    }

    DialogContext context(Player player, ActiveSession s) {
        return new DialogContext(player, s.npc, s.dialogId(), s.node);
    }

    private void onClick(Player player, long nonce, Button button) {
        ActiveSession s = sessions.get(player.getUniqueId());
        if (s == null
                || s.nonce != nonce
                || s.busy
                || !player.isOnline()
                || api.players().frozen(player.getUniqueId())) {
            return; // Stale screen, duplicate click, or in progress
        }
        if (expired(player, s)) return;
        if (!s.preview
                && !s.directionsOnly()
                && !nearNpc(player, s.npc, balance().optionDistance())) {
            api.messages().send(player, "npc.dialog.too_far");
            end(s, DialogEndReason.EXPIRED);
            return;
        }
        switch (button) {
            case ActiveSession.Replies(var page) -> show(player, s, page, 0);
            case Next() -> {
                s.page++;
                render(player, s);
            }
            case ActiveSession.Previous() -> {
                if (s.speech == null || s.page == 0) return;
                s.page--;
                render(player, s);
            }
            case CloseButton() -> {
                end(s, DialogEndReason.CLOSED);
                if (s.def == null && s.style.modal()) {
                    player.closeDialog();
                }
            }
            case Choose(int index) -> {
                if (s.def == null) {
                    // Close the session first, then deliver the result (so a new screen opened
                    // while handling the result is not closed)
                    IntConsumer callback = s.takeCallback();
                    end(s, DialogEndReason.CLOSED);
                    if (s.style.modal()) {
                        player.closeDialog();
                    }
                    if (callback != null) {
                        callback.accept(index);
                    }
                } else {
                    if (s.style.modal()) player.closeDialog();
                    actions.choose(player, s, index);
                }
            }
        }
    }

    private boolean nearNpc(Player player, NpcId npc, double distance) {
        Location at = npcs.home(npc);
        if (at == null) {
            return npcs.isNear(player, npc, distance);
        }
        return at.getWorld().equals(player.getWorld())
                && at.distanceSquared(Worlds.loc(player)) <= distance * distance;
    }

    void goTo(Player player, ActiveSession s, String node, Logger log) {
        DialogDef def = s.def;
        if (def == null || !def.nodes().containsKey(node)) {
            log.warn("대화 {}에 노드 '{}'가 없어 닫습니다", s.dialogId(), node);
            end(s, DialogEndReason.CLOSED);
            player.closeDialog();
            return;
        }
        s.node = node;
        s.page = 0;
        render(player, s);
    }

    void end(ActiveSession s, DialogEndReason reason) {
        if (sessions.get(s.player) != s) {
            return;
        }
        sessions.remove(s.player);
        s.nonce = -1;
        s.cancelAuto();
        Player player = Bukkit.getPlayer(s.player);
        if (player == null) {
            presenters.forget(s.player);
        } else {
            if (reason == DialogEndReason.CLOSED) presenters.finish(player);
            else presenters.clear(player, s.style);
            DialogDef def = s.def;
            if (def != null) {
                Bukkit.getPluginManager()
                        .callEvent(new DialogEndEvent(player, s.npc, def.id(), s.node, reason));
            }
        }
        // Cleanup must precede callbacks that can open another dialog.
        s.resolve(-1);
    }

    private boolean expired(Player player, ActiveSession s) {
        if (s.tutorial()
                || !s.shownAt.plusSeconds(balance().dialogTimeoutSeconds()).isBefore(Instant.now()))
            return false;
        api.messages().send(player, "npc.dialog.expired");
        end(s, DialogEndReason.EXPIRED);
        return true;
    }

    private void expireSessions() {
        Instant limit = Instant.now().minusSeconds(balance().dialogTimeoutSeconds());
        for (ActiveSession s : List.copyOf(sessions.values())) {
            if (!s.tutorial() && s.shownAt.isBefore(limit) && !s.busy) {
                end(s, DialogEndReason.EXPIRED);
            }
        }
    }

    /** Clean up non-modal conversations when the player walks away. */
    private void watch() {
        double distance = balance().optionDistance();
        for (ActiveSession s : List.copyOf(sessions.values())) {
            if (s.style.modal() || s.preview || s.busy || s.tutorial()) {
                continue;
            }
            Player player = Bukkit.getPlayer(s.player);
            if (player != null && !nearNpc(player, s.npc, distance)) {
                api.messages().send(player, "npc.dialog.too_far");
                end(s, DialogEndReason.EXPIRED);
            }
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            ActiveSession s = sessions.get(player.getUniqueId());
            if ((s != null && !s.style.modal()) || presenters.needsRefresh(player.getUniqueId())) {
                presenters.refresh(player);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        ActiveSession s = sessions.get(event.getPlayer().getUniqueId());
        if (s != null) {
            end(s, DialogEndReason.QUIT);
        }
        presenters.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        registry.unregisterAll(event.getPlugin());
    }

    /** Looks up a definition by dialog ID (command tab completion etc.). */
    public Optional<DialogDef> dialog(HarborId id) {
        return api.content().snapshot().get(DialogDef.TYPE, id);
    }
}
