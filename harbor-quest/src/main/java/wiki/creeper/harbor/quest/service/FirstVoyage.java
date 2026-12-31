package wiki.creeper.harbor.quest.service;

import io.papermc.paper.command.brigadier.Commands;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.WaypointService;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.service.VoyageGuides.Guide;

/** A player's first voyage, from the departure queue to a paid sale. Main thread. */
public final class FirstVoyage implements Listener {
    static final QuestId DRIFT = QuestId.parse("quest/main/ch0_drift");
    private static final String OWNER = "first_voyage";
    private final VoyageProgress progress;
    private final QuestEngine engine;
    private final VoyageGuides guides;

    public FirstVoyage(QuestEngine engine) {
        this.engine = engine;
        progress = new VoyageProgress(engine.api.flags(), engine.log);
        this.guides = engine.tracker().guides;
        var _ = engine.tasks.timer(5, 5, this::tick);
    }

    static boolean dock(QuestEngine engine) {
        return TutorialStep.dedicatedDock(
                engine.api.infra().serverId(),
                engine.balance().string("world.housing.server").orElse(""),
                engine.balance().string("world.housing.return_server").orElse("play"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        var hp = engine.api.players().get(id);
        if (hp.isEmpty() || progress.sold(id)) return;
        boolean onboarding = engine.isViewOnly() && ReoIntro.enroll(engine, p, hp.get());
        if (!onboarding && !p.hasPermission("harbor.quest")) return;
        var mode = engine.api.flags().playerValue(id, VoyageProgress.MODE);
        if (mode.isEmpty()) {
            if (dock(engine)) return;
            if (!onboarding
                    && (engine.api.flags().hasPlayer(id, "help/welcomed")
                            || engine.isCompleted(id, DRIFT)
                            || hp.get().playtime().toSeconds()
                                    >= engine.balance().integer("quest.tutorial.new_seconds", 600)))
                return;
            progress.guide(id, true);
        } else if (!mode.get().equals("on")) return;
        // Lobby quests start on the next tick, before the arrival delay expires.
        Guide pending = guides.start(id, true);
        var _ =
                engine.tasks.later(
                        Math.max(1, engine.balance().integer("quest.tutorial.arrival_ticks", 100)),
                        () -> {
                            if (!p.isOnline() || guides.get(id) != pending || !pending.waiting)
                                return;
                            if (engine.api
                                    .flags()
                                    .playerValue(id, VoyageProgress.MODE)
                                    .orElse("on")
                                    .equals("off")) {
                                remove(p);
                                return;
                            }
                            start(p, false);
                        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        UUID id = player.getUniqueId();
        remove(player);
        // A real disconnect can precede the sale receipt. Transfers already wait on this ticket.
        if (!progress.caught(id) || progress.sold(id)) return;
        var guard = engine.api.service(TradeGuard.class).orElse(null);
        if (guard != null && guard.check(player, "") instanceof HandoffBlocker.Delay delay) {
            progress.departing(id, delay.until());
            var _ =
                    delay.until()
                            .whenCompleteAsync(
                                    (value, error) -> {
                                        // TradeGuard releases its ticket just before Economy fires
                                        // FishSoldEvent.
                                        var _ =
                                                engine.tasks.later(
                                                        1,
                                                        () -> progress.settled(id, delay.until()));
                                    },
                                    engine.tasks.main());
        }
    }

    private void start(Player p, boolean manual) {
        UUID id = p.getUniqueId();
        Guide g = guides.start(id, false);
        if (manual) engine.tracker().hideGuidedTracking(p);
        g.resetIntro();
        g.manual = manual;
        g.last = null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void caught(FishCaughtEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        progress.catchFish(
                id, event.source(), event.released(), () -> engine.isCompleted(id, DRIFT));
    }

    void sale(UUID id) {
        progress.sale(id);
    }

    private TutorialStep.Display step(Player p) {
        UUID id = p.getUniqueId();
        var entry = engine.data(id).entries().get(DRIFT);
        boolean lobby = engine.isViewOnly();
        boolean dock = dock(engine);
        var display =
                TutorialStep.resolve(
                        lobby ? ReoIntro.step(engine, id) : dock ? TutorialStep.DEPART : null,
                        entry,
                        progress.caught(id),
                        progress.sold(id),
                        lobby || dock ? SessionState.IDLE : engine.deps.fishing().session(id));
        if (dock) return display.atDock();
        Guide guide = guides.get(id);
        return guide == null ? display : guide.display(display);
    }

    private void beginStory(Player p, Guide g, boolean ready) {
        UUID id = p.getUniqueId();
        QuestState state = engine.state(id, DRIFT);
        if (state != QuestState.AVAILABLE && state != QuestState.ACTIVE) return;
        if (!g.beginIntro(ready, engine.isBusy(id))) return;
        if (state == QuestState.ACTIVE) {
            engine.def(DRIFT).ifPresent(def -> engine.startCutsceneObjective(p, def));
            return;
        }
        var _ =
                engine.accept(p, DRIFT)
                        .whenCompleteAsync(
                                (ok, error) -> {
                                    if (guides.get(id) != g || Boolean.TRUE.equals(ok)) return;
                                    if (engine.state(id, DRIFT) == QuestState.ACTIVE)
                                        g.resetIntro();
                                    else g.interruptIntro();
                                },
                                engine.tasks.main());
    }

    private void tick() {
        for (UUID id : guides.players()) {
            Player p = Bukkit.getPlayer(id);
            Guide g = guides.get(id);
            if (p == null || g == null || g.waiting || engine.api.players().get(id).isEmpty())
                continue;
            if ((!g.manual && !engine.api.flags().hasPlayer(id, "help/welcomed"))
                    || guides.fighting(id)
                    || p.isDead()
                    || engine.api.players().frozen(id)
                    || engine.deps.cutscenes().isPlaying(p)
                    || p.getGameMode() == GameMode.SPECTATOR
                    || engine.deps.dialogs().session(p).isPresent()) {
                hide(p, g);
                continue;
            }
            var display = step(p);
            TutorialStep next = display.action();
            if (next == TutorialStep.INTRO) {
                boolean ready = ready(p, g.manual);
                beginStory(p, g, ready);
                if (!ready) {
                    hide(p, g);
                    continue;
                }
            }
            if (next == TutorialStep.DONE) {
                complete(p);
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.3f);
                remove(p);
                continue;
            }
            if (!display.equals(g.last) || g.bar == null) {
                if (g.shouldPrompt(next)) {
                    Component tip = text("tip." + next.key());
                    // Preserve clickable shortcuts and system notices; spoken directions use the
                    // HUD.
                    var speaker =
                            next == TutorialStep.CAST
                                    ? TutorialStep.BAWI.destination()
                                    : next.destination();
                    if (speaker != null
                            && (next == TutorialStep.MEET
                                    || next == TutorialStep.TOOLS
                                    || next == TutorialStep.HANSOL
                                    || next == TutorialStep.BAWI
                                    || next == TutorialStep.CAST)) {
                        engine.deps.dialogs().present(p, speaker, Speech.directions(tip), _ -> {});
                    } else p.sendMessage(tip);
                }
                g.last = display;
                Component title =
                        engine.api
                                .messages()
                                .get(
                                        "voyage.progress",
                                        Placeholder.unparsed(
                                                "step",
                                                Integer.toString(display.milestone().number)),
                                        Placeholder.component("goal", goal(display)));
                float progress = display.completed() / 6f;
                BossBar bar = g.bar;
                if (bar == null)
                    g.bar = engine.api.ui().showBossBar(p, title, progress, BossBar.Color.PINK);
                else bar.name(title).progress(progress);
            }
            marker(p, g, next);
        }
    }

    private boolean ready(Player p, boolean manual) {
        return (manual
                        || p.getGameMode() == GameMode.SURVIVAL
                        || p.getGameMode() == GameMode.ADVENTURE)
                && !p.isInsideVehicle()
                && p.getOpenInventory().getType() == InventoryType.CRAFTING
                && engine.tracker().worldId(p.getWorld()).equals("harbor_main")
                && engine.deps.npcs().busyReason(p).isEmpty()
                && !engine.deps.fishing().isFishing(p.getUniqueId());
    }

    private void marker(Player p, Guide g, TutorialStep step) {
        var b = engine.balance();
        var npc = step.destination();
        Location at;
        if (npc != null) {
            at = engine.deps.npcs().location(npc).orElse(null);
        } else if (step == TutorialStep.CAST
                && engine.tracker().worldId(p.getWorld()).equals("harbor_main")) {
            at =
                    new Location(
                            p.getWorld(),
                            b.number("quest.tutorial.pier_x", -51),
                            b.number("quest.tutorial.pier_y", 36),
                            b.number("quest.tutorial.pier_z", -126));
        } else {
            clearMarker(p, g);
            return;
        }
        if (at == null || !p.getWorld().equals(at.getWorld())) {
            clearMarker(p, g);
            return;
        }
        // Turning in place changes the arrow even when the locator marker has not moved.
        // Measure the real destination before the locator clamps distant positions.
        if (b.bool("quest.tracker.waypoint_actionbar", true)
                && (engine.isViewOnly() || !engine.deps.fishing().isFishing(p.getUniqueId()))) {
            Component label =
                    npc == null
                            ? text("goal." + step.key())
                            : engine.deps.npcs().displayName(p, npc);
            Component hint = engine.tracker().directionHint(p, at, label);
            long now = System.nanoTime();
            if (g.needsHint(hint, now)) {
                Duration quiet =
                        Duration.ofMillis(
                                Math.round(b.number("quest.tracker.waypoint_quiet_s", 3.0) * 1000));
                if (engine.api.ui().ambientActionBar(p, hint, quiet)) {
                    g.sentHint(
                            hint,
                            now
                                    + Math.round(
                                            b.number("quest.tracker.waypoint_keep_s", 1.5)
                                                    * 1_000_000_000));
                } else g.clearHint();
            }
        } else g.clearHint();
        Location marker =
                QuestLocator.clamp(
                        java.util.Objects.requireNonNull(p.getLocation()),
                        at,
                        b.number("quest.tracker.locator_clamp_m", 96));
        if (marker.equals(g.marker)) return;
        g.marker = marker;
        engine.api
                .waypoints()
                .set(
                        p,
                        OWNER,
                        List.of(
                                new WaypointService.Target(
                                        "goal",
                                        marker,
                                        "#57D5EB",
                                        null,
                                        b.number("waypoint.quest_range", 4096))));
    }

    private void clearMarker(Player p, Guide g) {
        if (g.marker != null) engine.api.waypoints().clear(p, OWNER);
        g.marker = null;
        g.clearHint();
    }

    void suspend(Player p) {
        Guide guide = guides.get(p.getUniqueId());
        if (guide != null) hide(p, guide);
    }

    private void hide(Player p, Guide g) {
        BossBar bar = g.bar;
        if (bar != null) engine.api.ui().hideBossBar(p, bar);
        g.bar = null;
        clearMarker(p, g);
    }

    private void remove(Player p) {
        Guide g = guides.remove(p.getUniqueId());
        if (g != null) hide(p, g);
    }

    public void stop() {
        Bukkit.getOnlinePlayers().forEach(this::remove);
        guides.clear();
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("튜토리얼")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission("harbor.quest"))
                        .executes(
                                c -> {
                                    book((Player) c.getSource().getSender());
                                    return 1;
                                })
                        .then(
                                Commands.literal("시작")
                                        .executes(
                                                c -> {
                                                    resume((Player) c.getSource().getSender());
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("끄기")
                                        .executes(
                                                c -> {
                                                    pause((Player) c.getSource().getSender());
                                                    return 1;
                                                }))
                        .build());
    }

    private void pause(Player p) {
        remove(p);
        progress.guide(p.getUniqueId(), false);
        p.sendMessage(text("paused"));
    }

    private void resume(Player p) {
        UUID id = p.getUniqueId();
        if (progress.sold(id)) {
            complete(p);
            return;
        }
        progress.guide(id, true);
        start(p, true);
        engine.api.guide(p, GuideTopic.TUTORIAL);
        if (engine.isViewOnly()) engine.intro.queue(p);
    }

    private void complete(Player p) {
        var next = QuestId.parse("quest/main/ch1_first_cast");
        var state = engine.state(p.getUniqueId(), next);
        p.sendMessage(text(state == QuestState.AVAILABLE ? "complete" : "complete_next"));
    }

    private Component text(String key) {
        return engine.api.messages().get("voyage." + key);
    }

    private Component goal(TutorialStep.Display display) {
        return text("goal." + display.action().key());
    }

    private void follow(Player p) {
        UUID id = p.getUniqueId();
        if (!p.isOnline()
                || engine.api.players().get(id).isEmpty()
                || engine.api.players().frozen(id)) return;
        p.closeInventory();
        // The menu may have stayed open across a scene, an equip, or a sale.
        var action = step(p).action();
        resume(p);
        switch (action) {
            case WEAR -> p.performCommand("보관함");
            case DEPART -> engine.api.proxy().requestDepart(id);
            case DOCK -> p.performCommand("부두 나가기");
            case SELL -> p.performCommand("판매");
            case CAST -> p.performCommand("미끼");
            default -> {}
        }
    }

    private void book(Player p) {
        if (engine.isViewOnly()) engine.intro.closeGreeting(p);
        UUID id = p.getUniqueId();
        Guide g = guides.get(id);
        var display = step(p);
        TutorialStep now = display.action();
        int stepNumber = display.milestone().number;
        Menu menu = new Menu(text("title"), 4);
        menu.caption(0, "" + display.completed());
        Material[] icons = {
            Material.OAK_BOAT,
            Material.SPYGLASS,
            Material.COMPASS,
            Material.NAUTILUS_SHELL,
            Material.FISHING_ROD,
            Material.GOLD_INGOT
        };
        int[] slots = {10, 11, 12, 14, 15, 16};
        for (int i = 0; i < slots.length; i++) {
            int n = i + 1;
            String state = stepNumber == n ? "current" : stepNumber > n ? "passed" : "later";
            var icon =
                    MenuIcons.of(
                            icons[i],
                            text("page.name" + n),
                            List.of(text(state), text("page.tip" + n)));
            menu.button(slots[i], icon, null);
        }
        if (now != TutorialStep.DONE) {
            menu.button(
                    22,
                    MenuIcons.of(
                            Material.HEART_OF_THE_SEA,
                            text("action." + now.key()),
                            List.of(goal(display))),
                    e -> menu.afterClick(p, () -> follow(p)));
            if (g != null)
                menu.button(
                        30,
                        MenuIcons.of(Material.GRAY_DYE, text("pause"), List.of(text("resume"))),
                        e ->
                                menu.afterClick(
                                        p,
                                        () -> {
                                            p.closeInventory();
                                            pause(p);
                                        }));
        } else
            menu.button(
                    22,
                    MenuIcons.of(Material.NETHER_STAR, text("done"), List.of(text("next"))),
                    e ->
                            menu.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        p.performCommand("오늘");
                                    }));
        menu.button(
                32,
                MenuIcons.of(Material.BARRIER, text("close"), List.of()),
                e -> p.closeInventory());
        menu.open(p);
    }
}
