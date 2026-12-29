package wiki.creeper.harbor.core.fx;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;

/**
 * A player's graphics settings (/설정, proposed), kept in persistent player flags: the presentation
 * intensity (the flag /낚시 설정 also writes, so both screens stay in sync) and the options turned off.
 * Stored as the off bits, so options added later start on for everyone.
 *
 * @param intensity 0 off (vanilla look, plain fallbacks), 1 reduced, 2 full
 * @param options bits of the options that are on ({@code FxShared.O_*})
 */
public record FxSettings(int intensity, int options) {

    static final String INTENSITY_FLAG = "fishing/settings/intensity";

    /** Off option bits as a decimal number; absent = everything on. */
    static final String OPTIONS_FLAG = "fx/settings/options";

    public static final FxSettings DEFAULT = new FxSettings(2, FxShared.O_ALL);

    public FxSettings {
        intensity = Math.clamp(intensity, 0, 2);
        options &= FxShared.O_ALL;
    }

    /** Presets of the settings screen (values in balance.yml {@code fx_settings.presets}). */
    public enum Preset {
        HIGH,
        MEDIUM,
        LOW,
        OFF;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The preset with this key (high, medium, low, off), or null. */
        public static @Nullable Preset byKey(String key) {
            for (Preset p : values()) {
                if (p.key().equals(key.trim().toLowerCase(Locale.ROOT))) {
                    return p;
                }
            }
            return null;
        }
    }

    public boolean on(FxOption option) {
        return (options & option.bit()) != 0;
    }

    /** Effective state for the panel, while keeping the user's individual choices. */
    public boolean active(FxOption option) {
        return intensity > 0 && on(option);
    }

    public FxSettings toggle(FxOption option) {
        return new FxSettings(intensity, options ^ option.bit());
    }

    public FxSettings withIntensity(int value) {
        return new FxSettings(value, options);
    }

    FxSettings switchEffects(boolean enabled) {
        return withIntensity(enabled ? (intensity == 0 ? 2 : intensity) : 0);
    }

    public static FxSettings of(FlagService flags, UUID player) {
        return of(flags, player, DEFAULT);
    }

    /**
     * The saved settings, or {@code fallback} for a player who never saved any (no intensity flag:
     * every save writes it, so its absence means /설정 and /낚시 설정 were never used).
     */
    public static FxSettings of(FlagService flags, UUID player, FxSettings fallback) {
        String intensity = flags.playerValue(player, INTENSITY_FLAG).orElse(null);
        if (intensity == null) {
            return fallback;
        }
        return parse(intensity, flags.playerValue(player, OPTIONS_FLAG).orElse(null));
    }

    /** From the stored flag values (null = absent; bad values fall back to the defaults). */
    static FxSettings parse(@Nullable String intensity, @Nullable String offBits) {
        return new FxSettings(
                parseInt(intensity, DEFAULT.intensity()), FxShared.O_ALL & ~parseInt(offBits, 0));
    }

    static final String SCALE_FLAG = "fx/settings/gui_scale";

    static int guiScale(FlagService flags, UUID player) {
        return Math.clamp(parseInt(flags.playerValue(player, SCALE_FLAG).orElse(null), 0), 0, 8);
    }

    private static int parseInt(@Nullable String s, int fallback) {
        if (s == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Off bits as stored in {@link #OPTIONS_FLAG}. */
    int offBits() {
        return FxShared.O_ALL & ~options;
    }

    /** Saves both flags. When complete (main thread), the flag cache holds the new values. */
    CompletableFuture<Void> save(FlagService flags, UUID player) {
        CompletableFuture<Void> opts =
                offBits() == 0
                        ? flags.unsetPlayer(player, OPTIONS_FLAG)
                        : flags.setPlayer(
                                player,
                                FlagService.Scope.PERM,
                                OPTIONS_FLAG,
                                String.valueOf(offBits()));
        return CompletableFuture.allOf(
                flags.setPlayer(
                        player, FlagService.Scope.PERM, INTENSITY_FLAG, String.valueOf(intensity)),
                opts);
    }

    // ------------------------------------------------------------------ Presets

    /**
     * The settings of a preset. {@link Preset#OFF} only sets intensity 0 and keeps the options, so
     * turning the presentation back on restores them.
     */
    public FxSettings preset(Preset preset, Balance balance) {
        if (preset == Preset.OFF) {
            return withIntensity(0);
        }
        return presetValue(preset, balance);
    }

    static FxSettings presetValue(Preset preset, Balance balance) {
        String path = "fx_settings.presets." + preset.key();
        int fallbackIntensity = preset == Preset.LOW ? 1 : preset == Preset.OFF ? 0 : 2;
        int intensity = balance.integer(path + ".intensity", fallbackIntensity);
        String on = balance.string(path + ".on").orElse(null);
        if (on != null) {
            return new FxSettings(intensity, bits(on));
        }
        String off = balance.string(path + ".off").orElse(defaultOff(preset));
        return new FxSettings(intensity, FxShared.O_ALL & ~bits(off));
    }

    private static String defaultOff(Preset preset) {
        return switch (preset) {
            case MEDIUM -> "particles, light_shafts, distortion";
            case LOW ->
                    "bloom, sky, fog, water, particles, light_shafts, distortion, camera,"
                            + " impact, weather, story";
            case HIGH, OFF -> "";
        };
    }

    /** Option bits of a comma separated key list (unknown keys are ignored). */
    static int bits(String keys) {
        int out = 0;
        for (String k : keys.split(",", -1)) {
            if (k.isBlank()) {
                continue;
            }
            out |= FxOption.byKey(k).map(FxOption::bit).orElse(0);
        }
        return out;
    }

    /** Which preset these settings are, or null for a custom mix. */
    public @Nullable Preset matching(Balance balance) {
        if (intensity == 0) {
            return Preset.OFF;
        }
        for (Preset p : new Preset[] {Preset.HIGH, Preset.MEDIUM, Preset.LOW}) {
            if (presetValue(p, balance).equals(this)) {
                return p;
            }
        }
        return null;
    }
}
