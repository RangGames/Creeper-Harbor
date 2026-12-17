package wiki.creeper.harbor.fishing.present;

import static wiki.creeper.harbor.fishing.present.FishingFx.FK_HALO;
import static wiki.creeper.harbor.fishing.present.FishingFx.FK_MEASURE;
import static wiki.creeper.harbor.fishing.present.FishingFx.FK_SPLASH;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.FxService.Effect;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.Locs;
import wiki.creeper.harbor.fishing.api.CardSkinProvider;
import wiki.creeper.harbor.fishing.content.FishingPresets;

/**
 * One-shot shader moments of the fishing loop on the shared page (Core FxService effect table): the
 * landing crown, the bite burst, the hook impact, jump spray, the catch (crown, light pillar,
 * sparkles, streaks, halo, impact frame, measuring ruler) and the HUD result card. Shader viewers
 * nearby get the effects; {@link #plain} runs the particle fallback for everyone else so nobody
 * sees both. Main thread only.
 */
final class FxMoments {

    /** Plain particle fallbacks reach this far (vanilla particles show up to 32 blocks). */
    static final double PLAIN_RADIUS = 48;

    private static final int WATER = 0xD8ECFF;
    private static final int WHITE = 0xFFFFFF;
    private static final int LANDING_TICKS = 22;
    private static final int BITE_TICKS = 26;
    private static final int IMPACT_TICKS = 9;
    private static final int CATCH_TICKS = 60;
    private static final int MEASURE_TITLE_TICKS = 34;
    private static final int MEASURE_TAPE_TICKS = 56;

    private final HarborApi api;
    private final Tasks tasks;
    private final Map<UUID, Integer> cards = new HashMap<>();
    private int cardSeq;

    FxMoments(HarborApi api, Tasks tasks) {
        this.api = api;
        this.tasks = tasks;
    }

    private FishingPresets presets() {
        return api.content().snapshot().single(FishingPresets.TYPE);
    }

    private double radius() {
        return presets().shader().viewRadius();
    }

    /** Runs {@code action} for every player near {@code at} who has no shader layer. */
    void plain(Location at, double radius, Consumer<Player> action) {
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        double r2 = radius * radius;
        for (Player p : w.getPlayers()) {
            if (Locs.of(p).distanceSquared(at) <= r2 && !api.fx().enabled(p, FxOption.FISHING)) {
                action.accept(p);
            }
        }
    }

    private void around(Effect e, double radius) {
        api.fx().effect(e, radius, FxOption.FISHING);
    }

    // ------------------------------------------------------------------ Cast · bite · hook

    /** Landing cosmetic radius (blocks, proposed value) and life (ticks). */
    private static final double CAST_SKIN_RADIUS = 1.6;

    private static final int CAST_SKIN_TICKS = 56;

    /** Bobber landing: small crown and rings, or the caster's landing skin (-1 = none). */
    void land(Location at, int skin) {
        double r = radius() * 0.6;
        around(
                new Effect(
                        FK_SPLASH,
                        FishingFx.FS_SPLASH_LAND,
                        at,
                        0.45,
                        0.8,
                        0,
                        LANDING_TICKS,
                        WATER),
                r);
        if (skin >= 0) {
            around(
                    new Effect(
                            FxShared.K_CAST_SKIN,
                            skin,
                            at,
                            CAST_SKIN_RADIUS,
                            0,
                            0,
                            CAST_SKIN_TICKS,
                            WHITE),
                    r);
        } else {
            around(new Effect(FxShared.K_RIPPLE, 0, at, 2.2, 2, 0, 40, WATER), r);
        }
    }

    /** Bite burst at the bobber: grade colored crown, shock ring and rings. */
    void bite(Location hook, FishingPresets.GradePreset preset) {
        int rgb = FishingFx.rgb(preset.markColor());
        double scale = Math.clamp(preset.shadowScale(), 0.4, 4.0);
        double r = radius();
        around(
                new Effect(
                        FK_SPLASH,
                        FishingFx.FS_SPLASH_BITE,
                        hook,
                        0.5 + 0.25 * scale,
                        1.0 + 0.4 * scale,
                        0,
                        BITE_TICKS,
                        rgb),
                r);
        around(new Effect(FxShared.K_SHOCK, 0, hook, 1.6 + scale, 0, 0, 18, rgb), r);
        around(new Effect(FxShared.K_RIPPLE, 0, hook, 3 + scale, 3, 0, 40, rgb), r);
    }

    /** Hooking: shock at the bobber and, for the flag impact, an impact frame for the caster. */
    void hook(Player player, Location hook, FishingPresets.GradePreset preset, boolean impact) {
        int rgb = FishingFx.rgb(preset.markColor());
        around(new Effect(FxShared.K_SHOCK, 0, hook, 2.5, 0, 0, 14, WHITE), radius());
        around(
                new Effect(FK_SPLASH, FishingFx.FS_SPLASH_CATCH, hook, 0.6, 1.2, 0, 22, rgb),
                radius());
        FxService.View v = api.fx().view(player, FxOption.FISHING);
        if (impact && v != null) {
            v.effect(new Effect(FxShared.K_IMPACT, 0, hook, 1, 0, 0, IMPACT_TICKS, rgb));
        }
    }

    /** Jump: spray thrown along the fish heading. */
    void jump(Location at, double heading, int rgb) {
        double r = radius();
        around(new Effect(FK_SPLASH, FishingFx.FS_SPLASH_JUMP, at, 0.9, 2.2, heading, 30, rgb), r);
        around(new Effect(FxShared.K_RIPPLE, 0, at, 3.5, 3, 0, 40, WATER), r);
    }

    // ------------------------------------------------------------------ Catch

    /**
     * Catch moment at the water spot the fish came out of.
     *
     * @param full false when a Shop cosmetic replaced the catch presentation (crown only)
     */
    void caught(
            Player player,
            Location spot,
            FishDef fish,
            FishingPresets.GradePreset preset,
            FishingPresets.Stage stage,
            int intensity,
            boolean full) {
        FishingPresets presets = presets();
        int rgb = FishingFx.rgb(preset.markColor());
        int g = FishingFx.gradeCode(fish.grade());
        double r = radius();
        around(new Effect(FK_SPLASH, FishingFx.FS_SPLASH_CATCH, spot, 0.7, 1.6, 0, 28, rgb), r);
        around(new Effect(FxShared.K_RIPPLE, 0, spot, 3, 3, 0, 40, WATER), r);
        if (!full) {
            return;
        }
        Location up = spot.clone().add(0, 1, 0);
        if (stage.has("pillar") && presets.shows(intensity, "pillar")) {
            around(
                    new Effect(
                            FxShared.K_PILLAR,
                            0,
                            spot,
                            0.3 + 0.15 * g,
                            8 + 4 * g,
                            0,
                            CATCH_TICKS,
                            rgb),
                    r);
            around(new Effect(FxShared.K_GLOW, 0, up, 3 + g, 0, 0, 40, rgb), r);
        }
        if (fish.grade().isAtLeast(Grade.RARE)) {
            around(new Effect(FxShared.K_SPARK, 0, up, 1 + 0.2 * g, 0, 0, 30, rgb), r);
            around(new Effect(FxShared.K_SHOCK, 0, spot, 2 + g, 0, 0, 20, rgb), r);
        }
        if (stage.has("streaks") && presets.shows(intensity, "streaks")) {
            around(new Effect(FxShared.K_STREAKS, 0, up, 0.7 + 0.2 * g, 8 + 3 * g, 0, 24, rgb), r);
        }
        if (stage.has("halo") && presets.shows(intensity, "halo")) {
            boolean rainbow = stage.has("rainbow") && presets.shows(intensity, "rainbow");
            around(
                    new Effect(
                            FK_HALO,
                            rainbow ? FishingFx.FS_HALO_RAINBOW : FishingFx.FS_HALO_GOLD,
                            spot,
                            1.4 + 0.3 * g,
                            6 + 2 * g,
                            0,
                            70,
                            rgb),
                    r);
        }
        FxService.View v = api.fx().view(player, FxOption.FISHING);
        if (v != null && stage.has("impact") && presets.shows(intensity, "impact")) {
            v.effect(new Effect(FxShared.K_IMPACT, 0, spot, 1, 0, 0, IMPACT_TICKS + 2, rgb));
        }
    }

    /** Measuring moment: a ruler drawn out to the fish length in front of the player. */
    void measure(
            Player player, double sizeCm, FishingPresets.Measure measure, boolean tape, int rgb) {
        if (measure == FishingPresets.Measure.ACTIONBAR) {
            return;
        }
        FxService.View v = api.fx().view(player, FxOption.FISHING);
        if (v == null) {
            return;
        }
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) {
            dir = new Vector(0, 0, 1);
        }
        dir.normalize();
        boolean taped = measure == FishingPresets.Measure.TAPE && tape;
        Location at = eye.clone().add(dir.clone().multiply(taped ? 1.75 : 2.0)).add(0, -0.62, 0);
        double length = Math.clamp(sizeCm / 100.0, 0.5, 2.4);
        double facing = Math.atan2(-dir.getX(), -dir.getZ());
        v.effect(
                new Effect(
                        FK_MEASURE,
                        0,
                        at,
                        1,
                        length,
                        facing,
                        taped ? MEASURE_TAPE_TICKS : MEASURE_TITLE_TICKS,
                        rgb));
    }

    /** HUD result card for a few seconds (presets.yml shader.card_ticks). */
    void card(Player player, FishDef fish, double sizeCm, Quality quality, boolean first) {
        int ticks = presets().shader().cardTicks();
        FxService.View v = api.fx().view(player, FxOption.HUD);
        if (v == null || ticks <= 0) {
            return;
        }
        int hud = FxShared.HUD_BASE;
        v.set(hud + FxShared.H_CARD_KIND, FishingFx.FC_KIND_CATCH);
        v.set(hud + FxShared.H_CARD_VALUE, FishingFx.cardSize(sizeCm));
        CardSkinProvider skins = Bukkit.getServicesManager().load(CardSkinProvider.class);
        v.set(
                hud + FxShared.H_CARD_GRADE,
                FishingFx.cardGrade(
                        fish.grade(),
                        quality.stars(),
                        first,
                        skins == null ? 0 : skins.cardSkin(player)));
        v.set(
                hud + FxShared.H_CARD_COLOR,
                FxShared.rgb565(FishingFx.rgb(presets().of(fish.grade()).markColor())));
        v.stamp(hud + FxShared.H_CARD_START);
        FxScene.widget(v, FxShared.W_CARD, true);
        int seq = ++cardSeq;
        UUID uuid = player.getUniqueId();
        cards.put(uuid, seq);
        var _ =
                tasks.later(
                        ticks,
                        () -> {
                            // Only if no newer card replaced it
                            if (!cards.remove(uuid, seq) || !player.isOnline()) {
                                return;
                            }
                            FxService.View now = api.fx().view(player, FxOption.HUD);
                            if (now != null
                                    && now.get(hud + FxShared.H_CARD_KIND)
                                            == FishingFx.FC_KIND_CATCH) {
                                now.clear(hud + FxShared.H_CARD_KIND, 5);
                                FxScene.widget(now, FxShared.W_CARD, false);
                            }
                        });
    }

    void forget(UUID player) {
        cards.remove(player);
    }
}
