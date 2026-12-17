package wiki.creeper.harbor.fishing.present;

import static wiki.creeper.harbor.fishing.present.FishingFx.FI_BOBBER;
import static wiki.creeper.harbor.fishing.present.FishingFx.FI_COLOR;
import static wiki.creeper.harbor.fishing.present.FishingFx.FI_FISH;
import static wiki.creeper.harbor.fishing.present.FishingFx.FI_SHAPE;
import static wiki.creeper.harbor.fishing.present.FishingFx.FI_STAMP;
import static wiki.creeper.harbor.fishing.present.FishingFx.FI_STATE;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.fishing.api.CastSkinProvider;

/**
 * Per viewer state of the fishing block and the HUD fishing gauge on the shared shader page: what
 * the caster's shader reads every frame (bobber, fish shadow, phase, grade, legendary sky) and the
 * gauge values the HUD draws during a fight. Callers send it every tick while a cast is live and
 * {@link #idle} otherwise. Viewers with intensity 0 get nothing (no view). Main thread only.
 */
public final class FxScene {

    private static final int HUD = FxShared.HUD_BASE;
    private static final int HUD_FISH_FIRST = FxShared.H_FISH_TENSION;
    private static final int HUD_FISH_SIZE = FxShared.H_FISH_DANGER - FxShared.H_FISH_TENSION + 1;

    /**
     * One tick of the cast.
     *
     * @param phase {@link FishingFx#FI_PHASE_WAIT}, BITE or FIGHT
     * @param heading fish heading (radians, 0 = +Z toward +X)
     * @param length shadow length (blocks)
     * @param pattern {@code FishingFx.FI_PAT_*}
     */
    public record SceneState(
            int phase,
            Grade grade,
            int rgb,
            Location bobber,
            Location fish,
            double heading,
            double length,
            boolean tint,
            boolean sky,
            int pattern,
            boolean telegraph,
            boolean reeling) {}

    /**
     * Fishing gauge of the HUD (fight or Boss tension session).
     *
     * @param progress 0 (fresh fish) .. 1 (landed)
     * @param state {@link FishingFx#hudState}
     * @param warn tension is at or past the warning level
     * @param danger tension ratio where the danger zone starts (the warning level)
     */
    public record Gauge(
            double tension,
            double safeLow,
            double safeHigh,
            double progress,
            int state,
            int rgb,
            boolean warn,
            double danger) {}

    /** What this module wrote to a viewer's page. */
    private static final class Track {
        int phase;
        boolean block;
        boolean gauge;
        boolean warn;
    }

    private final HarborApi api;
    private final Map<UUID, Track> tracks = new HashMap<>();

    FxScene(HarborApi api) {
        this.api = api;
    }

    /**
     * Writes one tick of the cast (and the gauge while fighting).
     *
     * <p>The fishing block follows the viewer's fishing option (/설정), the gauge their HUD option:
     * Core clears a block when its option goes off.
     *
     * @return true when the HUD shows the gauge (skip the action bar gauge)
     */
    public boolean scene(Player player, SceneState st, @Nullable Gauge gauge) {
        FxService.View v = api.fx().view(player, FxOption.FISHING);
        FxService.View hud = api.fx().view(player, FxOption.HUD);
        CastSkinProvider skins = Bukkit.getServicesManager().load(CastSkinProvider.class);
        int skin = skins == null ? -1 : skins.castSkin(player);
        surface(player, st, skin);
        if (v == null && hud == null) {
            tracks.remove(player.getUniqueId());
            return false;
        }
        Track tr = tracks.computeIfAbsent(player.getUniqueId(), u -> new Track());
        if (v != null) {
            block(v, tr, st, skin);
        } else {
            tr.block = false;
        }
        if (hud == null) {
            tr.gauge = false;
            return false;
        }
        if (gauge != null) {
            writeGauge(hud, tr, gauge);
        } else if (tr.gauge) {
            clearGauge(hud, tr);
        }
        return true;
    }

    private static final Particle.DustOptions FOAM =
            new Particle.DustOptions(Color.fromRGB(0xC3F6FF), .85f);

    // Transient effects leave every observer's own fishing scene and gauge untouched.
    private void surface(Player owner, SceneState st, int skin) {
        int tick = Bukkit.getCurrentTick() + owner.getEntityId();
        boolean fight = st.phase() == FishingFx.FI_PHASE_FIGHT;
        boolean dive =
                fight && st.pattern() == FishingFx.FI_PAT_DIVE && !st.telegraph() && tick % 2 == 0;
        int period = fight ? 16 : 40;
        boolean ripple = tick % period == 0;
        if (!dive && !ripple) return;
        Location at = (fight ? st.fish() : st.bobber()).clone();
        at.setY(st.bobber().getY());
        var viewers = FishPickups.viewers(owner, at);
        if (ripple) {
            var wave =
                    new FxService.Effect(
                            skin >= 0 ? FxShared.K_CAST_SKIN : FxShared.K_RIPPLE,
                            Math.max(skin, 0),
                            at,
                            fight ? 1.55 : 2.4,
                            2,
                            0,
                            period,
                            0xD8ECFF);
            for (Player viewer : viewers) {
                var view = api.fx().view(viewer, FxOption.FISHING);
                if (view == null) {
                    viewer.spawnParticle(Particle.SPLASH, at, 5, .3, .04, .3, .02);
                } else if (!viewer.equals(owner)) {
                    view.effect(wave);
                }
            }
        }
        if (!dive) return;
        // Two curling foam arms follow the fish on the surface, even without shader depth.
        double phase = (tick % 24) * Math.PI / 12;
        for (int i = 0; i < 6; i++) {
            double r = .24 + .18 * i;
            double angle = phase + i * .52;
            double x = r * Math.cos(angle);
            double z = r * Math.sin(angle);
            for (int side : new int[] {-1, 1}) {
                Location point = at.clone().add(side * x, .15, side * z);
                for (Player viewer : viewers) {
                    viewer.spawnParticle(Particle.DUST, point, 1, FOAM);
                    if (i == 5)
                        viewer.spawnParticle(Particle.SPLASH, point, 3, .05, .03, .05, .025);
                }
            }
        }
    }

    private static void block(FxService.View v, Track tr, SceneState st, int skin) {
        int base = FxShared.FISH_BASE;
        if (!tr.block || tr.phase != st.phase()) {
            v.stamp(base + FI_STAMP);
            tr.phase = st.phase();
        }
        tr.block = true;
        Location b = st.bobber();
        v.setPos(base + FI_BOBBER, b.getX(), b.getY(), b.getZ());
        Location f = st.fish();
        v.setPos(base + FI_FISH, f.getX(), f.getY(), f.getZ());
        v.set(base + FI_SHAPE, FishingFx.shape(st.heading(), st.length()));
        v.set(base + FI_COLOR, FxShared.rgb565(st.rgb()));
        v.set(
                base + FI_STATE,
                FishingFx.state(
                                st.phase(),
                                st.grade(),
                                st.tint(),
                                st.pattern(),
                                st.reeling(),
                                st.sky(),
                                st.telegraph())
                        | FishingFx.skinBits(skin));
    }

    /**
     * Gauge only (Boss tension sessions, no fishing block).
     *
     * @return true when the HUD shows it
     */
    public boolean gauge(Player player, Gauge gauge) {
        FxService.View v = api.fx().view(player, FxOption.HUD);
        if (v == null) {
            tracks.remove(player.getUniqueId());
            return false;
        }
        writeGauge(v, tracks.computeIfAbsent(player.getUniqueId(), u -> new Track()), gauge);
        return true;
    }

    /** No cast live: clears the block (and the gauge unless a tension session keeps it). */
    public void idle(Player player, boolean keepGauge) {
        Track tr = tracks.get(player.getUniqueId());
        if (tr == null) {
            return;
        }
        FxService.View v = api.fx().view(player, FxOption.FISHING);
        if (v != null && tr.block) {
            v.clear(FxShared.FISH_BASE, FxShared.FISH_SIZE);
        }
        FxService.View hud = api.fx().view(player, FxOption.HUD);
        if (hud != null && tr.gauge && !keepGauge) {
            clearGauge(hud, tr);
        }
        tr.block = false;
        tr.phase = 0;
        if (!keepGauge) {
            tr.gauge = false;
        }
        if (!tr.block && !tr.gauge) {
            tracks.remove(player.getUniqueId());
        }
    }

    /** Clears the gauge (tension session closed). */
    public void clearGauge(Player player) {
        Track tr = tracks.get(player.getUniqueId());
        FxService.View v = api.fx().view(player, FxOption.HUD);
        if (tr != null && v != null && tr.gauge) {
            clearGauge(v, tr);
        }
    }

    void forget(UUID player) {
        tracks.remove(player);
    }

    private static void writeGauge(FxService.View v, Track tr, Gauge g) {
        if (!tr.gauge) {
            v.set(HUD + FxShared.H_FISH_WARN, FxShared.NEVER);
            tr.warn = false;
        }
        tr.gauge = true;
        v.set(HUD + FxShared.H_FISH_TENSION, FxShared.ratio(g.tension()));
        v.set(HUD + FxShared.H_FISH_SAFE_LO, FxShared.ratio(g.safeLow()));
        v.set(HUD + FxShared.H_FISH_SAFE_HI, FxShared.ratio(g.safeHigh()));
        v.set(HUD + FxShared.H_FISH_PROGRESS, FxShared.ratio(g.progress()));
        v.set(HUD + FxShared.H_FISH_STATE, g.state());
        v.set(HUD + FxShared.H_FISH_COLOR, FxShared.rgb565(g.rgb()));
        v.set(HUD + FxShared.H_FISH_DANGER, FxShared.ratio(g.danger()));
        if (g.warn() && !tr.warn) {
            v.stamp(HUD + FxShared.H_FISH_WARN);
        }
        tr.warn = g.warn();
        widget(v, FxShared.W_FISHING, true);
    }

    private static void clearGauge(FxService.View v, Track tr) {
        v.clear(HUD + HUD_FISH_FIRST, HUD_FISH_SIZE);
        widget(v, FxShared.W_FISHING, false);
        tr.gauge = false;
        tr.warn = false;
    }

    /** Sets or clears one HUD widget bit, keeping the other modules' bits. */
    static void widget(FxService.View v, int bit, boolean on) {
        int slot = HUD + FxShared.H_WIDGETS;
        int w = v.get(slot);
        int next = on ? w | bit : w & ~bit;
        if (next != w) {
            v.set(slot, next);
        }
    }
}
