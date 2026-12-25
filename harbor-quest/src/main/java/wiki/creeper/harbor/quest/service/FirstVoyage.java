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
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.WaypointService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.service.VoyageGuides.Guide;

/** A player's first voyage, from the departure queue to a paid sale. Main thread. */
public final class FirstVoyage implements Listener {
    static final QuestId DRIFT = QuestId.parse("quest/main/ch0_drift");
    private static final String MODE = "tutorial/voyage";
    private static final String FISH = "tutorial/rod_catch";
    private static final String SOLD = "tutorial/first_sale";
    private static final String OWNER = "first_voyage";
    private final QuestEngine engine;
    private final VoyageGuides guides;

    public FirstVoyage(QuestEngine engine) {
        this.engine = engine;
        this.guides = engine.tracker().guides;
        var _ = engine.tasks.timer(5, 5, this::tick);
    }

    private boolean flag(UUID id, String key) {
        return engine.api.flags().hasPlayer(id, key);
    }

    private void save(UUID id, String key, String value) {
        var _ =
                engine.api
                        .flags()
                        .setPlayer(id, FlagService.Scope.PERM, key, value)
                        .exceptionally(
                                error -> {
                                    engine.log.warn(
                                            "Tutorial progress save failed for {}", id, error);
                                    return null;
                                });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        var hp = engine.api.players().get(id);
        if (hp.isEmpty() || flag(id, SOLD)) return;
        boolean onboarding = engine.isViewOnly() && ReoIntro.enroll(engine, p, hp.get());
        if (!onboarding && !p.hasPermission("harbor.quest")) return;
        var mode = engine.api.flags().playerValue(id, MODE);
        if (mode.isEmpty()) {
            if (!onboarding
                    && (flag(id, "help/welcomed")
                            || engine.isCompleted(id, DRIFT)
                            || hp.get().playtime().toSeconds()
                                    >= engine.balance().integer("quest.tutorial.new_seconds", 600)))
                return;
            save(id, MODE, "on");
        } else if (!mode.get().equals("on")) return;
        // Lobby quests start on the next tick, before the arrival delay expires.
        Guide pending = guides.start(id, true);
        var _ =
                engine.tasks.later(
                        Math.max(1, engine.balance().integer("quest.tutorial.arrival_ticks", 100)),
                        () -> {
                            if (!p.isOnline() || guides.get(id) != pending || !pending.waiting)
                                return;
                            if (flag(id, SOLD)
                                    || engine.api
                                            .flags()
                                            .playerValue(id, MODE)
                                            .orElse("on")
                                            .equals("off")) {
                                remove(p);
                                return;
                            }
                            start(p, false);
                        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        remove(e.getPlayer());
    }

    private void start(Player p, boolean manual) {
        UUID id = p.getUniqueId();
        if (flag(id, SOLD)) return;
        Guide g = guides.start(id, false);
        if (manual) engine.tracker().hideGuidedTracking(p);
        g.caught |= flag(id, FISH);
        g.attempted = false;
        g.manual = manual;
        g.last = null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void caught(FishCaughtEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Guide g = guides.get(id);
        if (g == null
                || g.waiting
                || g.caught
                || event.source() != CatchSource.ROD
                || event.released()
                || !engine.isCompleted(id, DRIFT)) return;
        g.caught = true;
        save(id, FISH, "1");
    }

    void sale(UUID id) {
        Guide g = guides.get(id);
        if (g == null || g.waiting || !g.caught || g.sold) return;
        g.sold = true;
        save(id, SOLD, "1");
    }

    private TutorialStep.Display step(Player p, @Nullable Guide g) {
        UUID id = p.getUniqueId();
        var entry = engine.data(id).entries().get(DRIFT);
        boolean lobby = engine.isViewOnly();
        return TutorialStep.resolve(
                lobby ? ReoIntro.step(engine, id) : null,
                entry,
                g == null ? flag(id, FISH) : g.caught,
                g == null ? flag(id, SOLD) : g.sold,
                lobby ? SessionState.IDLE : engine.deps.fishing().session(id));
    }

    private void tick() {
        for (UUID id : guides.players()) {
            Player p = Bukkit.getPlayer(id);
            Guide g = guides.get(id);
            if (p == null || g == null || g.waiting || engine.api.players().get(id).isEmpty())
                continue;
            if (guides.fighting(id)
                    || p.isDead()
                    || engine.api.players().frozen(id)
                    || engine.deps.cutscenes().isPlaying(p)
                    || p.getGameMode() == GameMode.SPECTATOR
                    || engine.deps.dialogs().session(p).isPresent()) {
                hide(p, g);
                continue;
            }
            var display = step(p, g);
            TutorialStep next = display.action();
            if (next == TutorialStep.INTRO
                    && !g.attempted
                    && ready(p, g.manual)
                    && engine.state(id, DRIFT) == QuestState.AVAILABLE) {
                g.attempted = true;
                var _ = engine.accept(p, DRIFT);
            }
            if (next == TutorialStep.DONE) {
                p.sendMessage(text("complete"));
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
                        engine.deps.dialogs().say(p, speaker, tip, null);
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
                float progress = display.milestone().number / 6f;
                BossBar bar = g.bar;
                if (bar == null)
                    g.bar = engine.api.ui().showBossBar(p, title, progress, BossBar.Color.BLUE);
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
                            b.number("quest.tutorial.pier_x", -6.5),
                            b.number("quest.tutorial.pier_y", 42),
                            b.number("quest.tutorial.pier_z", -96.5));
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
        save(p.getUniqueId(), MODE, "off");
        p.sendMessage(text("paused"));
    }

    private void resume(Player p) {
        UUID id = p.getUniqueId();
        if (flag(id, SOLD)) {
            p.sendMessage(text("complete"));
            return;
        }
        save(id, MODE, "on");
        start(p, true);
        if (engine.isViewOnly()) return;
        if (engine.state(id, DRIFT).open()) {
            engine.def(DRIFT).ifPresent(def -> engine.startCutsceneObjective(p, def));
        }
    }

    private Component text(String key) {
        return engine.api.messages().get("voyage." + key);
    }

    private Component goal(TutorialStep.Display display) {
        // The lobby offers departure, but shows the same destination as the main server.
        TutorialStep goal =
                display.action() == TutorialStep.DEPART ? display.milestone() : display.action();
        return text("goal." + goal.key());
    }

    private void book(Player p) {
        UUID id = p.getUniqueId();
        Guide g = guides.get(id);
        var display = step(p, g != null && g.waiting ? null : g);
        TutorialStep now = display.action();
        int stepNumber = display.milestone().number;
        Menu menu = new Menu(text("title"), 4);
        menu.caption(0, "" + Math.clamp(stepNumber - 1, 0, 6));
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
                    e ->
                            menu.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        resume(p);
                                        if (now == TutorialStep.WEAR) p.performCommand("보관함");
                                        else if (now == TutorialStep.DEPART)
                                            engine.api.proxy().requestDepart(id);
                                        else if (now == TutorialStep.SELL) p.performCommand("판매");
                                        else if (now == TutorialStep.CAST) p.performCommand("미끼");
                                    }));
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
