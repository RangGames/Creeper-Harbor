package wiki.creeper.harbor.fishing.session;

import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.fishing.present.CatchPresenter;
import wiki.creeper.harbor.fishing.present.FishingFx;
import wiki.creeper.harbor.fishing.present.FxScene;

/**
 * Feeds a session to the shared shader page every tick ({@link FxScene}): the fishing block while
 * waiting, biting and fighting (bobber, fish shadow, legendary sky) and the HUD fishing gauge
 * during the fight and Boss tension sessions. Main thread only.
 */
final class SessionFx {

    /** Shadow depth below the bobber when there is no shadow control. */
    private static final double DEPTH = 1.2;

    private final CatchPresenter presenter;
    private final CastContext ctx;

    SessionFx(CatchPresenter presenter, CastContext ctx) {
        this.presenter = presenter;
        this.ctx = ctx;
    }

    /**
     * One tick of a fishing session.
     *
     * @param input this tick's minigame input (fight only)
     * @return true when the HUD shows the gauge (skip the action bar gauge)
     */
    boolean tick(Player player, FishingSession s, Minigame.@Nullable Input input) {
        int phase =
                switch (s.state) {
                    case WAITING -> FishingFx.FI_PHASE_WAIT;
                    case BITE -> FishingFx.FI_PHASE_BITE;
                    case MINIGAME -> FishingFx.FI_PHASE_FIGHT;
                    default -> 0;
                };
        FishDef fish = s.fish;
        Location hookLoc = s.hookLoc;
        if (phase == 0 || fish == null || hookLoc == null) {
            presenter.scene().idle(player, false);
            return false;
        }
        Location bobber = hookLoc;
        FishHook hook = s.hook;
        if (phase != FishingFx.FI_PHASE_FIGHT && hook != null && hook.isValid()) {
            bobber = FishingManager.loc(hook);
        }
        ShadowControl shadow = s.shadow;
        Location fishAt = shadow != null ? shadow.position() : hookLoc.clone().add(0, -DEPTH, 0);
        double heading = shadow != null ? shadow.heading() : 0;
        Minigame game = s.minigame;
        int pattern = FishingFx.FI_PAT_NONE;
        boolean telegraph = false;
        FxScene.Gauge gauge = null;
        if (phase == FishingFx.FI_PHASE_FIGHT && game != null && input != null) {
            Minigame.Pattern warning = game.warning();
            telegraph = warning != null;
            pattern = patternOf(telegraph ? warning : game.active());
            gauge =
                    gauge(
                            game,
                            input,
                            fish.grade(),
                            presenter.gradeColor(fish),
                            pattern,
                            telegraph);
        }
        boolean sky =
                phase >= FishingFx.FI_PHASE_BITE && presenter.biteSky(fish, s.settings.intensity());
        FxScene.SceneState st =
                new FxScene.SceneState(
                        phase,
                        fish.grade(),
                        presenter.gradeColor(fish),
                        bobber,
                        fishAt,
                        heading,
                        presenter.shadowLength(fish),
                        shadow != null && shadow.tinted(),
                        sky,
                        pattern,
                        telegraph,
                        s.inputSneak);
        return presenter.scene().scene(player, st, gauge);
    }

    /**
     * One tick of a Boss tension session (gauge only).
     *
     * @return true when the HUD shows the gauge
     */
    boolean tension(Player player, Minigame game, Minigame.Input input, Grade grade) {
        Minigame.Pattern warning = game.warning();
        boolean telegraph = warning != null;
        int pattern = patternOf(telegraph ? warning : game.active());
        int rgb = FishingFx.rgb(ctx.presets().of(grade).markColor());
        return presenter.scene().gauge(player, gauge(game, input, grade, rgb, pattern, telegraph));
    }

    private FxScene.Gauge gauge(
            Minigame game,
            Minigame.Input input,
            Grade grade,
            int rgb,
            int pattern,
            boolean telegraph) {
        int dir =
                switch (game.direction()) {
                    case LEFT -> FishingFx.FH_DIR_LEFT;
                    case RIGHT -> FishingFx.FH_DIR_RIGHT;
                    case CENTER -> 0;
                };
        int state =
                FishingFx.hudState(
                        input.reeling(),
                        telegraph,
                        dir,
                        pattern,
                        grade,
                        game.followsDirection(input));
        return new FxScene.Gauge(
                game.tension(),
                game.safeLow(),
                game.safeHigh(),
                1.0 - game.hpRatio(),
                state,
                rgb,
                game.tension() >= ctx.balance().tensionWarn(),
                ctx.balance().tensionWarn());
    }

    private static int patternOf(Minigame.@Nullable Pattern p) {
        return FishingFx.pattern(p == null ? null : p.name().toUpperCase(Locale.ROOT));
    }

    /** Clears the block (state check not needed: the session is over). */
    void idle(Player player, boolean keepGauge) {
        presenter.scene().idle(player, keepGauge);
    }
}
