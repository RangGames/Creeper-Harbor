package wiki.creeper.harbor.fishing.session;

import static wiki.creeper.harbor.fishing.session.FishingManager.loc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.WorldBorderService;
import wiki.creeper.harbor.fishing.api.MinigameResult;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.fishing.api.TensionSession;
import wiki.creeper.harbor.fishing.api.TensionSpec;
import wiki.creeper.harbor.fishing.api.event.FishingSessionEndEvent;
import wiki.creeper.harbor.fishing.api.event.MinigameEndEvent;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.present.CatchPresenter;
import wiki.creeper.harbor.fishing.roll.BaitRule;

/**
 * Minigame progress (docs 20 3.4 MINIGAME → RESULT). Advances fishing minigames and Boss tension
 * sessions every tick; when finished, handles bait deduction/return and failure presentation, and
 * on success hands off to CatchRewards. Main thread only.
 */
final class MinigameRunner {

    private final HarborApi api;
    private final CastContext ctx;
    private final FishingGear gear;
    private final MythicHolds mythic;
    private final MinigameDisplay display;
    private final CastHandler casts;
    private final CatchRewards rewards;
    private final CatchPresenter presenter;
    private final MinigameStats stats;
    private final MacroGuard macro;
    private final SessionFx fx;
    private final RandomGenerator random;
    private final Map<UUID, FishingSession> sessions;
    private final Map<UUID, TensionSessionImpl> tensions;

    MinigameRunner(
            HarborApi api,
            CastContext ctx,
            FishingGear gear,
            MythicHolds mythic,
            MinigameDisplay display,
            CastHandler casts,
            CatchRewards rewards,
            CatchPresenter presenter,
            MinigameStats stats,
            MacroGuard macro,
            SessionFx fx,
            RandomGenerator random,
            Map<UUID, FishingSession> sessions,
            Map<UUID, TensionSessionImpl> tensions) {
        this.api = api;
        this.ctx = ctx;
        this.gear = gear;
        this.mythic = mythic;
        this.display = display;
        this.casts = casts;
        this.rewards = rewards;
        this.presenter = presenter;
        this.stats = stats;
        this.macro = macro;
        this.fx = fx;
        this.random = random;
        this.sessions = sessions;
        this.tensions = tensions;
    }

    // ------------------------------------------------------------------ Tension sessions (Boss)

    /** FishingService.openTension. */
    Optional<TensionSession> openTension(Player player, TensionSpec spec) {
        UUID uuid = player.getUniqueId();
        if (tensions.containsKey(uuid)) {
            return Optional.empty();
        }
        FishingSession s = sessions.get(uuid);
        if (s != null && s.state == SessionState.MINIGAME) {
            abort(player, MinigameResult.ABORTED);
        } else if (s != null && s.state != SessionState.IDLE) {
            casts.endEarly(player, s, FishingSessionEndEvent.Reason.INTERRUPTED);
        }
        FishingBalance b = ctx.balance();
        FishingBalance.MinigameSpec base = b.minigame(spec.grade());
        FishingBalance.MinigameSpec adjusted =
                new FishingBalance.MinigameSpec(
                        spec.hp() > 0 ? spec.hp() : base.hp(),
                        base.tensionRise() * spec.tensionRiseMult(),
                        base.releaseRate(),
                        base.reelPerTick(),
                        spec.patterns() ? base.patterns() : 0,
                        base.patternIntervalSeconds(),
                        base.safeLow(),
                        base.safeWidth(),
                        // A slack line never ends an external session: only a snapped line
                        // (tension 1) or leaving does. Otherwise not reeling for a moment
                        // reported "line broke" on boss anchors (proposed)
                        Integer.MAX_VALUE,
                        base.phased());
        Minigame game =
                new Minigame(
                        adjusted,
                        ctx.gear(player, spec.extraLineStrength(), false),
                        b.lineStrengthStep(),
                        random);
        TensionSessionImpl session =
                new TensionSessionImpl(uuid, game, spec, () -> closeTension(player));
        session.baseYaw = loc(player).getYaw();
        // Shown on the first tick only when the shader HUD does not draw the gauge: a second
        // vanilla bar would cover the shader UI (the Boss encounter has its own bar)
        session.bar =
                BossBar.bossBar(
                        spec.title(),
                        1f,
                        MinigameDisplay.barColor(spec.grade()),
                        BossBar.Overlay.PROGRESS);
        tensions.put(uuid, session);
        display.lockMovement(player, true);
        // No help text here: the caller explains its own controls once (Boss anchor guide).
        // Sending it on every open repeated two chat lines each time a broken line re-hooked
        return Optional.of(session);
    }

    private void closeTension(Player player) {
        TensionSessionImpl t = tensions.remove(player.getUniqueId());
        if (t == null) {
            return;
        }
        BossBar bar = t.bar;
        if (bar != null && t.barShown) {
            api.ui().hideBossBar(player, bar);
        }
        t.barShown = false;
        if (t.borderWarn) {
            api.worldBorders().clear(player, WorldBorderService.Priority.FISHING_TENSION);
        }
        t.rod.reset(player);
        display.lockMovement(player, false);
        presenter.scene().clearGauge(player);
    }

    // ------------------------------------------------------------------ Tick

    void tickMinigame(Player player, FishingSession s) {
        Minigame game = s.minigame;
        FishDef fish = s.fish;
        if (game == null || fish == null) {
            return;
        }
        Minigame.Pattern warningBefore = game.warning();
        Minigame.Input input =
                display.input(
                        player,
                        s.inputSneak,
                        s.inputLeft,
                        s.inputRight,
                        s.settings.lookMode(),
                        s.baseYaw);
        var lesson = s.lesson;
        if (lesson != null) {
            lesson.practice(game, input.reeling());
            boolean hud = fx.tick(player, s, input);
            var hint =
                    api.messages()
                            .get(
                                    "fishing.practice."
                                            + lesson.step().name().toLowerCase(Locale.ROOT));
            if (!hud || lesson.remind()) {
                api.ui()
                        .actionBar(
                                player,
                                hud
                                        ? hint
                                        : MinigameDisplay.gauge(game, input)
                                                .appendSpace()
                                                .append(hint));
            }
            if (lesson.step() == FirstFishing.Step.PLAY) {
                s.lesson = null;
                var _ =
                        api.flags()
                                .setPlayer(
                                        player.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.PERM,
                                        FirstFishing.DONE);
                if (!hud) player.sendMessage(hint);
            }
            return;
        }
        MinigameResult result = game.tick(input);
        trackReelSwitch(s, input.reeling(), game.ticks());
        Minigame.Pattern warning = game.warning();
        if (warning != null && warningBefore == null) {
            api.ui()
                    .title(
                            player,
                            Component.empty(),
                            api.messages()
                                    .get(
                                            "fishing.pattern."
                                                    + warning.name().toLowerCase(Locale.ROOT)),
                            Duration.ZERO,
                            Duration.ofMillis(700),
                            Duration.ofMillis(200));
        }
        ShadowControl shadow = s.shadow;
        if (shadow != null) {
            shadow.tickFight(game.direction(), game.ticks());
            if (game.active() == Minigame.Pattern.JUMP && s.lastActive != Minigame.Pattern.JUMP) {
                shadow.jump(
                        presenter.jumpViewers(s.settings.intensity())
                                ? display.nearby(player)
                                : List.of());
                Location at = shadow.position();
                Location hookLoc = s.hookLoc;
                presenter.jumpSpray(
                        new Location(
                                at.getWorld(),
                                at.getX(),
                                hookLoc != null ? hookLoc.getY() : at.getY() + 1.2,
                                at.getZ()),
                        shadow.heading(),
                        fish);
            }
        }
        s.lastActive = game.active();
        if (game.phase() > s.lastPhase) {
            s.lastPhase = game.phase();
            display.phaseSky(player, game.phase(), s.settings.intensity(), fish);
        }
        display.warnBorder(player, game.tension(), s.borderWarn, w -> s.borderWarn = w);
        s.rod.update(player, game.tension(), presenter.rodBendSteps(s.settings.intensity()));
        s.reel = display.reelSound(player, s.inputSneak, s.reel);
        boolean hud = fx.tick(player, s, input);
        if (game.ticks() % 2 == 0) {
            if (!hud) {
                api.ui().actionBar(player, MinigameDisplay.gauge(game, input));
            }
            BossBar bar = s.bar;
            if (bar != null) {
                bar.progress((float) game.hpRatio());
            }
        }
        if (result != null) {
            end(player, s, result);
        }
    }

    /** Records the interval since the last reel/release switch (MacroGuard rhythm signal). */
    private static void trackReelSwitch(FishingSession s, boolean reeling, int tick) {
        if (reeling == s.lastReeling) {
            return;
        }
        if (s.lastSwitchTick >= 0) {
            s.reelSwitches.add(tick - s.lastSwitchTick);
        }
        s.lastSwitchTick = tick;
        s.lastReeling = reeling;
    }

    void tickTension(TensionSessionImpl t) {
        Player player = Bukkit.getPlayer(t.player());
        if (player == null) {
            t.close(MinigameResult.ESCAPED);
            return;
        }
        if (!t.isActive()) {
            return;
        }
        boolean rodInHand =
                player.getInventory().getItemInMainHand().getType() == Material.FISHING_ROD;
        if (!rodInHand) {
            if (!t.paused) {
                t.paused = true;
                display.lockMovement(player, false);
                t.reel = display.reelSound(player, false, t.reel);
            }
            // The line goes slack instead of holding the tension it had
            t.game().relax();
            // Keep the shader HUD gauge in step with the slackening line
            var _ =
                    fx.tension(
                            player,
                            t.game(),
                            new Minigame.Input(false, false, false),
                            t.spec().grade());
            if (t.game().ticks() % 2 == 0 || player.getTicksLived() % 10 == 0) {
                api.ui().actionBar(player, api.messages().get("fishing.tension.paused"));
            }
            return;
        }
        if (t.paused) {
            t.paused = false;
            t.baseYaw = loc(player).getYaw();
            display.lockMovement(player, true);
        }
        Minigame game = t.game();
        FishingSettings settings = FishingSettings.of(api.flags(), player.getUniqueId());
        Minigame.Input input =
                display.input(
                        player,
                        inputSneak(player),
                        inputLeft(player),
                        inputRight(player),
                        settings.lookMode(),
                        t.baseYaw);
        MinigameResult result = game.tick(input);
        display.warnBorder(player, game.tension(), t.borderWarn, w -> t.borderWarn = w);
        t.rod.update(player, game.tension(), presenter.rodBendSteps(settings.intensity()));
        t.reel = display.reelSound(player, inputSneak(player), t.reel);
        boolean hud = fx.tension(player, game, input, t.spec().grade());
        if (game.ticks() % 2 == 0) {
            if (!hud) {
                api.ui().actionBar(player, MinigameDisplay.gauge(game, input));
            }
            BossBar bar = t.bar;
            if (bar != null) {
                bar.progress((float) game.hpRatio());
                if (hud == t.barShown) {
                    if (hud) {
                        api.ui().hideBossBar(player, bar);
                    } else {
                        player.showBossBar(bar);
                    }
                    t.barShown = !hud;
                }
            }
        }
        if (result != null) {
            t.finish(result);
        }
    }

    private boolean inputSneak(Player player) {
        FishingSession s = sessions.get(player.getUniqueId());
        return s != null && s.inputSneak;
    }

    private boolean inputLeft(Player player) {
        FishingSession s = sessions.get(player.getUniqueId());
        return s != null && s.inputLeft;
    }

    private boolean inputRight(Player player) {
        FishingSession s = sessions.get(player.getUniqueId());
        return s != null && s.inputRight;
    }

    // ------------------------------------------------------------------ End · abort

    /** Handles the minigame end (success, failure, abort). */
    private void end(Player player, FishingSession s, MinigameResult result) {
        FishDef fish = s.fish;
        Minigame game = s.minigame;
        BossBar bar = s.bar;
        if (bar != null) {
            api.ui().hideBossBar(player, bar);
        }
        s.bar = null;
        s.reel.stop();
        s.reel = HarborSounds.Loop.NONE;
        s.rod.reset(player);
        display.lockMovement(player, false);
        if (s.borderWarn) {
            api.worldBorders().clear(player, WorldBorderService.Priority.FISHING_TENSION);
        }
        if (s.lastPhase > 1) {
            player.resetPlayerWeather();
            player.resetPlayerTime();
        }
        RegionId region = s.region;
        ItemId bait = s.bait;
        boolean legendBait = s.legendBait;
        Runnable baitRefund = s.baitRefund;
        Location hookLoc = s.hookLoc;
        FishingSession.MythicHold hold = s.mythic;
        CastHandler.closeShadow(s, result == MinigameResult.CAUGHT);
        fx.idle(player, tensions.containsKey(player.getUniqueId()));
        macro.recordReelSwitches(player, List.copyOf(s.reelSwitches));
        s.state = SessionState.RESULT;
        s.clearCast();
        if (fish == null || game == null) {
            return;
        }
        stats.record(fish.grade(), result, game.ticks(), Instant.now());
        Bukkit.getPluginManager()
                .callEvent(new MinigameEndEvent(player, fish, result, game.ticks()));
        if (hold != null && result != MinigameResult.CAUGHT) {
            // Return the mythic reservation
            mythic.releaseMythic(hold);
        }
        if (bait != null && player.isOnline()) {
            if (BaitRule.consumeOnResult(legendBait, result, fish.grade())) {
                gear.consumeBait(player, bait);
            }
            if (baitRefund != null && BaitRule.refund(result, true)) {
                baitRefund.run();
            }
        }
        switch (result) {
            case CAUGHT -> {
                if (region != null) {
                    rewards.catchFish(player, s, fish, region, hookLoc);
                    s.catches.landed(fish.id(), Instant.now());
                }
            }
            case LINE_BROKE -> {
                gear.damageRod(player);
                presenter.step(hookLoc != null ? hookLoc : loc(player), "line_snap");
                api.messages().send(player, "fishing.result.line_broke");
            }
            case ESCAPED -> {
                gear.damageRod(player);
                presenter.step(
                        hookLoc != null ? hookLoc : loc(player),
                        fish.grade().isAtLeast(Grade.RARE) ? "escape_big" : "escape");
                api.messages().send(player, "fishing.result.escaped");
            }
            case ABORTED -> {
                // Forced move (maintenance) etc.: normal bait was returned above
            }
        }
    }

    /** Ends it as a failure if in a minigame (bait already deducted, pity kept). */
    void abort(Player player, MinigameResult reason) {
        FishingSession s = sessions.get(player.getUniqueId());
        Minigame game = s == null ? null : s.minigame;
        if (s != null && game != null && s.state == SessionState.MINIGAME) {
            game.abort(reason);
            end(player, s, reason);
        }
    }
}
