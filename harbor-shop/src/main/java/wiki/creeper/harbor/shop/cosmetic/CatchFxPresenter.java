package wiki.creeper.harbor.shop.cosmetic;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.fishing.api.CardSkinProvider;
import wiki.creeper.harbor.fishing.api.CastSkinProvider;
import wiki.creeper.harbor.fishing.api.CatchPresentationOverride;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CatchFxPreset;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Catch effect cosmetic (Fishing CatchPresentationOverride implementation, docs 20 12.4). Plays the
 * light beam, fireworks and sound in the equipped catch_fx's colors and shape instead. Intensity
 * (beam height, fireworks or not) uses the per-grade values as-is (shop.yml catch_fx, same values
 * as the Fishing grade presets), and follows the player's effect intensity setting (0 minimal · 1
 * normal · 2 maximum). Chat text, announcements and titles are still sent by Fishing.
 *
 * <p>A preset with a shader skin (catch_fx.yml shader, proposed) draws that skin on the shared
 * shader page (Common FxShared K_CATCH_SKIN) for viewers with the fishing layer on; the light
 * pillar particles then go only to players without it. Admins can try skins without owning them
 * ({@link #preview}, /harbor catchfx).
 *
 * <p>It is also the bobber landing skin provider (Fishing CastSkinProvider): the shader skin of the
 * equipped line_fx, or the one an admin is trying ({@link #previewCast}).
 */
public final class CatchFxPresenter
        implements CatchPresentationOverride, CastSkinProvider, CardSkinProvider, Listener {

    private static final int VIEW_RADIUS = 48;

    /** Skin life (ticks, proposed value). */
    private static final int SKIN_TICKS = 90;

    /** Skins are drawn this far in front of the player, over the water they reeled from. */
    private static final double SKIN_AHEAD = 3.5;

    private final ShopRuntime rt;

    /** Landing skin radius (blocks) and life (ticks), as Fishing draws it (proposed values). */
    private static final double CAST_RADIUS = 1.6;

    private static final int CAST_TICKS = 56;

    /** Sample catch shown by the number skin preview: 123.4 cm, legendary, three stars. */
    private static final int SAMPLE_MM = 1234;

    private static final int SAMPLE_GRADE = 4;
    private static final int SAMPLE_STARS = 3;
    private static final int SAMPLE_COLOR = 0xFFAA00;
    private static final int CARD_TICKS = 100;

    /**
     * Preview value: show the default presentation even if a cosmetic is equipped (skin released).
     * -1 (no preview) follows the equipped cosmetic.
     */
    public static final int NONE = -2;

    /**
     * Skins being tried are permanent player flags (value = skin), so they survive restarts,
     * reconnects and server moves (proposed flag names).
     */
    private static final String CATCH_FLAG = "shop/catchfx/catch";

    private static final String CAST_FLAG = "shop/catchfx/cast";
    private static final String CARD_FLAG = "shop/catchfx/card";

    public CatchFxPresenter(ShopRuntime rt) {
        this.rt = rt;
    }

    // ------------------------------------------------------------------ Preview

    /**
     * Makes the player's catches use this skin (-1 = back to the equipped cosmetic, NONE =
     * default).
     */
    public void preview(Player player, int skin) {
        store(player, CATCH_FLAG, skin);
    }

    /** The skin the player is trying, -1 if none. */
    public int previewOf(Player player) {
        return stored(player, CATCH_FLAG);
    }

    /** Plays a skin in front of the player now, sized for the grade. */
    public void play(Player player, int skin, Grade grade) {
        drawSkin(spotOf(player), skin, grade, 0xFFFFFF);
    }

    /**
     * Makes the player's bobber landings use this skin (-1 = back to the equipped line_fx, NONE =
     * default).
     */
    public void previewCast(Player player, int skin) {
        store(player, CAST_FLAG, skin);
    }

    /** The landing skin the player is trying, -1 if none. */
    public int castPreviewOf(Player player) {
        return stored(player, CAST_FLAG);
    }

    /** Plays a landing skin in front of the player now. */
    public void playCast(Player player, int skin) {
        rt.api()
                .fx()
                .effect(
                        new FxService.Effect(
                                FxShared.K_CAST_SKIN,
                                skin,
                                spotOf(player),
                                CAST_RADIUS,
                                0,
                                0,
                                CAST_TICKS,
                                0xFFFFFF),
                        VIEW_RADIUS,
                        FxOption.FISHING);
    }

    @Override
    public int castSkin(Player player) {
        int preview = castPreviewOf(player);
        if (preview == NONE) {
            return -1;
        }
        if (preview >= 0) {
            return preview;
        }
        HarborId equipped =
                rt.profile(player.getUniqueId()).equipped().get(CosmeticDef.Category.LINE_FX);
        if (equipped == null) {
            return -1;
        }
        return rt.cosmetic(equipped).map(CosmeticDef::skin).orElse(-1);
    }

    /**
     * Makes the player's catch cards use this number skin (-1 = back to the equipped card_fx, NONE
     * = default).
     */
    public void previewCard(Player player, int skin) {
        store(player, CARD_FLAG, skin);
    }

    /** The number skin the player is trying, -1 if none. */
    public int cardPreviewOf(Player player) {
        return stored(player, CARD_FLAG);
    }

    @Override
    public int cardSkin(Player player) {
        int preview = cardPreviewOf(player);
        if (preview == NONE) {
            return 0;
        }
        if (preview >= 0) {
            return preview;
        }
        HarborId equipped =
                rt.profile(player.getUniqueId()).equipped().get(CosmeticDef.Category.CARD_FX);
        if (equipped == null) {
            return 0;
        }
        return Math.max(0, rt.cosmetic(equipped).map(CosmeticDef::skin).orElse(0));
    }

    /**
     * Shows a sample catch card (123.4 cm) with this number skin on the player's HUD for a few
     * seconds, the way Fishing shows a real one.
     */
    public void playCard(Player player, int skin) {
        FxService.View v = rt.api().fx().view(player, FxOption.HUD);
        if (v == null) {
            return;
        }
        int hud = FxShared.HUD_BASE;
        v.set(hud + FxShared.H_CARD_KIND, 1);
        v.set(hud + FxShared.H_CARD_VALUE, SAMPLE_MM);
        v.set(
                hud + FxShared.H_CARD_GRADE,
                SAMPLE_GRADE
                        | (SAMPLE_STARS << 4)
                        | ((skin & FxShared.CARD_SKIN_MASK) << FxShared.CARD_SKIN_SHIFT));
        v.set(hud + FxShared.H_CARD_COLOR, FxShared.rgb565(SAMPLE_COLOR));
        v.stamp(hud + FxShared.H_CARD_START);
        int start = v.get(hud + FxShared.H_CARD_START);
        int widgets = hud + FxShared.H_WIDGETS;
        v.set(widgets, v.get(widgets) | FxShared.W_CARD);
        var _ =
                rt.tasks()
                        .later(
                                CARD_TICKS,
                                () -> {
                                    if (!player.isOnline()) {
                                        return;
                                    }
                                    FxService.View now = rt.api().fx().view(player, FxOption.HUD);
                                    // Only if no newer card (a real catch) replaced the sample
                                    if (now != null
                                            && now.get(hud + FxShared.H_CARD_START) == start) {
                                        now.clear(hud + FxShared.H_CARD_KIND, 5);
                                        now.set(widgets, now.get(widgets) & ~FxShared.W_CARD);
                                    }
                                });
    }

    private void store(Player player, String flag, int skin) {
        var flags = rt.api().flags();
        UUID uuid = player.getUniqueId();
        if (skin == -1) {
            if (flags.hasPlayer(uuid, flag)) {
                var _ = flags.unsetPlayer(uuid, flag);
            }
        } else {
            var _ = flags.setPlayer(uuid, FlagService.Scope.PERM, flag, String.valueOf(skin));
        }
    }

    private int stored(Player player, String flag) {
        Optional<String> value = rt.api().flags().playerValue(player.getUniqueId(), flag);
        if (value.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(value.get());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ Presentation

    @Override
    public boolean present(Player player, CatchPresentation info) {
        int previewSkin = previewOf(player);
        if (previewSkin == NONE) {
            return false;
        }
        CatchFxPreset fx = preset(player);
        if (fx == null && previewSkin < 0) {
            return false;
        }
        int skin = previewSkin >= 0 ? previewSkin : fx == null ? -1 : fx.skin();
        ShopSettings.FxStrength strength = rt.settings().fx(info.fish().grade());
        Location at = info.at();
        List<String> colors = fx == null ? List.of("#ffffff") : fx.pillarColors();
        @Nullable List<Player> plain = null;
        if (skin >= 0) {
            drawSkin(spotOf(player), skin, info.fish().grade(), rgb(colors.getFirst()));
            plain = plainViewers(at);
        }
        Fx.spawn(
                fx == null ? "splash" : fx.splashParticle(),
                colors.getFirst(),
                at,
                12,
                0.4,
                VIEW_RADIUS);
        if (fx != null) {
            // Fishing plays the reel-in and grade catch sounds. The cosmetic sound (harbor: or
            // vanilla) is added only if present
            HarborSounds.playAt(
                    at, fx.sound(), HarborSounds.Options.DEFAULT.withSource(Sound.Source.PLAYER));
        }
        if (info.intensity() >= 1 && strength.pillarHeight() > 0) {
            String particle = fx == null ? "dust" : fx.pillarParticle();
            for (int i = 0; i < strength.pillarHeight() * 2; i++) {
                Fx.spawn(
                        particle,
                        colors.get(i % colors.size()),
                        at.clone().add(0, 0.5 + i * 0.5, 0),
                        3,
                        0.05,
                        VIEW_RADIUS,
                        plain);
            }
        }
        if (fx != null && info.intensity() >= 2 && strength.firework()) {
            Fx.firework(
                    at.clone().add(0, Math.max(2, strength.pillarHeight()), 0),
                    fx.fireworkType(),
                    fx.fireworkColors());
        }
        return true;
    }

    private @Nullable CatchFxPreset preset(Player player) {
        HarborId equipped =
                rt.profile(player.getUniqueId()).equipped().get(CosmeticDef.Category.CATCH_FX);
        if (equipped == null) {
            return null;
        }
        Optional<CatchFxPreset> preset =
                rt.cosmetic(equipped)
                        .map(CosmeticDef::preset)
                        .flatMap(
                                id ->
                                        id == null
                                                ? Optional.empty()
                                                : rt.snapshot().get(CatchFxPreset.TYPE, id));
        return preset.orElse(null);
    }

    /** Skin on the shared shader page of everyone nearby with the fishing layer on. */
    private void drawSkin(Location spot, int skin, Grade grade, int rgb) {
        int g =
                switch (grade) {
                    case COMMON -> 0;
                    case UNCOMMON -> 1;
                    case RARE -> 2;
                    case EPIC -> 3;
                    case LEGENDARY -> 4;
                    case MYTHIC -> 5;
                };
        rt.api()
                .fx()
                .effect(
                        new FxService.Effect(
                                FxShared.K_CATCH_SKIN,
                                skin,
                                spot,
                                1.2 + 0.25 * g,
                                4.0 + 1.5 * g,
                                0,
                                SKIN_TICKS,
                                rgb),
                        VIEW_RADIUS,
                        FxOption.FISHING);
    }

    /** Where a skin is drawn: in front of the player at their feet height. */
    private static Location spotOf(Player player) {
        double yaw = Math.toRadians(player.getYaw());
        return new Location(
                player.getWorld(),
                player.getX() - Math.sin(yaw) * SKIN_AHEAD,
                player.getY(),
                player.getZ() + Math.cos(yaw) * SKIN_AHEAD);
    }

    /** Players near {@code at} who do not see the fishing shader layer. */
    private List<Player> plainViewers(Location at) {
        List<Player> out = new ArrayList<>();
        World w = at.getWorld();
        if (w == null) {
            return out;
        }
        for (Player p : w.getPlayers()) {
            double dx = p.getX() - at.getX();
            double dy = p.getY() - at.getY();
            double dz = p.getZ() - at.getZ();
            if (dx * dx + dy * dy + dz * dz <= (double) VIEW_RADIUS * VIEW_RADIUS
                    && !rt.api().fx().enabled(p, FxOption.FISHING)) {
                out.add(p);
            }
        }
        return out;
    }

    private static int rgb(String hex) {
        return hex.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(hex.substring(1), 16) : 0xFFFFFF;
    }

    /** Effect fireworks deal no damage. */
    @EventHandler(ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework fw
                && fw.getPersistentDataContainer().has(Fx.FX_TAG)) {
            event.setCancelled(true);
        }
    }
}
