package wiki.creeper.harbor.core.api;

import java.util.Locale;
import java.util.Optional;
import wiki.creeper.harbor.common.fx.FxShared;

/**
 * One graphics option of /설정 (proposed): a part of the shader presentation a player can turn off on
 * a weak PC. Keys and bits are stable (stored in player flags, mirrored in the shaders as {@code
 * SH_O_*}). Domain options (fishing, boss, sea events, story, HUD) are enforced on the server: an
 * off domain gets a null {@link FxService#view(org.bukkit.entity.Player, FxOption)} and falls back
 * to its plain presentation. Look options (sky, fog, water…) are enforced in the shaders.
 */
public enum FxOption {
    BLOOM(FxShared.O_BLOOM, Cost.HIGH),
    SKY(FxShared.O_SKY, Cost.MEDIUM),
    FOG(FxShared.O_FOG, Cost.LOW),
    WATER(FxShared.O_WATER, Cost.MEDIUM),
    PARTICLES(FxShared.O_PARTICLES, Cost.HIGH),
    LIGHT_SHAFTS(FxShared.O_LIGHT_SHAFTS, Cost.MEDIUM),
    DISTORTION(FxShared.O_DISTORTION, Cost.LOW),
    CAMERA(FxShared.O_CAMERA, Cost.LOW),
    IMPACT(FxShared.O_IMPACT, Cost.LOW),
    WEATHER(FxShared.O_WEATHER, Cost.HIGH),
    FISHING(FxShared.O_FISHING, Cost.LOW),
    BOSS(FxShared.O_BOSS, Cost.MEDIUM),
    STORY(FxShared.O_STORY, Cost.MEDIUM),
    HUD(FxShared.O_HUD, Cost.LOW);

    /** GPU cost of an option (shown to players as High / Medium / Low). */
    public enum Cost {
        LOW,
        MEDIUM,
        HIGH;

        /** Message key of the label. */
        public String messageKey() {
            return "fx_settings.cost." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** Region look options: the ambience block is only written when one of them is on. */
    public static final int AMBIENCE_BITS =
            FxShared.O_SKY
                    | FxShared.O_FOG
                    | FxShared.O_WATER
                    | FxShared.O_PARTICLES
                    | FxShared.O_LIGHT_SHAFTS;

    private final int bit;
    private final Cost cost;

    FxOption(int bit, Cost cost) {
        this.bit = bit;
        this.cost = cost;
    }

    /** Stable key (balance.yml presets, logs): {@code light_shafts}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Bit in the option mask ({@code FxShared.O_*}). */
    public int bit() {
        return bit;
    }

    public Cost cost() {
        return cost;
    }

    /** Message key of the option's name. */
    public String nameKey() {
        return "fx_settings.option." + key() + ".name";
    }

    /** Message key of the tooltip (what it changes). */
    public String tipKey() {
        return "fx_settings.option." + key() + ".tip";
    }

    public static Optional<FxOption> byKey(String key) {
        String k = key.trim().toLowerCase(Locale.ROOT);
        for (FxOption o : values()) {
            if (o.key().equals(k)) {
                return Optional.of(o);
            }
        }
        return Optional.empty();
    }
}
