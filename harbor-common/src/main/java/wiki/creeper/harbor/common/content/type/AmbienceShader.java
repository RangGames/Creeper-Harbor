package wiki.creeper.harbor.common.content.type;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Shader look of a region or a time-of-day phase (world/ambience.yml {@code shader:}, drawn by the
 * pack's {@code fx_ambience.glsl} on the shared shader page, proposed). A region names a {@link
 * Style} (which effects the shader draws: painted sky, sea glints, spores, heat haze...) and sets
 * the look values; a phase only overrides values and is blended in by its strength. Values left out
 * keep the region's (or {@link Param#fallback}). No server API.
 *
 * @param style shader style (region only; null in phases)
 * @param values ratio values 0..1 by parameter (ratio parameters only)
 * @param colors 0xRRGGBB by parameter (color parameters only)
 * @param particles particle scale for players who see the shader (region only, null = default)
 * @param blend crossfade ticks when entering or leaving the region (region only, null = default)
 */
public record AmbienceShader(
        @Nullable Style style,
        Map<Param, Double> values,
        Map<Param, Integer> colors,
        @Nullable Double particles,
        @Nullable Integer blend) {

    /** Particle scale for shader viewers when {@code particles} is left out (proposed). */
    public static final double DEFAULT_PARTICLES = 0.5;

    /** Crossfade ticks when {@code blend} is left out (proposed). */
    public static final int DEFAULT_BLEND = 60;

    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    public AmbienceShader {
        values = Map.copyOf(values);
        colors = Map.copyOf(colors);
    }

    /** Shader style: which region effects the shader draws (ids mirror fx_ambience.glsl). */
    public enum Style implements Keyed {
        /** Harbor sunset sea: glints, foam lines, warm painted sky. */
        HARBOR(1),
        /** Moss swamp: green haze, glowing spores, murky water. */
        SWAMP(2),
        /** Coral isles: clear turquoise water, strong caustics. */
        CORAL(3),
        /** Lava lake: smoky crimson sky, heat haze, rising embers. */
        LAVA(4),
        /** Frost fjord: snow mist on the water, falling snow, night aurora. */
        FJORD(5),
        /** Ash trench: darkness and bioluminescent motes. */
        TRENCH(6),
        /** Void sea: star sky with aurora ribbons, shimmer, violet motes. */
        VOID(7),
        /** Sky, fog, water and grading only. */
        PLAIN(8);

        private final int id;

        Style(int id) {
            this.id = id;
        }

        /** Shader style id (AMB_S_* in fx_ambience.glsl). */
        public int id() {
            return id;
        }

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** One look value (YAML key, color or 0..1 ratio, and the value when nobody sets it). */
    public enum Param {
        /** How much the painted sky replaces the vanilla sky. */
        SKY_BLEND("sky_blend", false, 0, 0),
        /** Color filter of the painted sky (white = as painted). */
        SKY_TINT("sky_tint", true, 0, 0xFFFFFF),
        FOG_COLOR("fog_color", true, 0, 0xB8C8D8),
        /** Fog thickness (1 = about 24 blocks of visibility). */
        FOG_DENSITY("fog_density", false, 0, 0),
        /** How fast the fog thins out above the water (0 = flat, 1 = hugs the water). */
        FOG_HEIGHT("fog_height", false, 0.5, 0),
        /** Shadow/midtone tint of the color grading. */
        GRADE_COLOR("grade_color", true, 0, 0xFFFFFF),
        /** Color grading and tonemap strength. */
        GRADE("grade", false, 0, 0),
        WATER_COLOR("water_color", true, 0, 0x3A7FB0),
        /** Color of glowing things: plankton, spores, motes, embers. */
        GLOW_COLOR("glow_color", true, 0, 0x5EF2D6),
        /** Light shafts toward the sun (or moon). */
        SHAFTS("shafts", false, 0, 0),
        /** Low mist layer over the water (dawn mist, fjord snow mist). */
        MIST("mist", false, 0, 0),
        /** Glow on the water and of the style's motes (night plankton, spores). */
        GLOW("glow", false, 0, 0);

        private final String key;
        private final boolean color;
        private final double fallback;
        private final int fallbackColor;

        Param(String key, boolean color, double fallback, int fallbackColor) {
            this.key = key;
            this.color = color;
            this.fallback = fallback;
            this.fallbackColor = fallbackColor;
        }

        public String key() {
            return key;
        }

        public boolean color() {
            return color;
        }

        /** Ratio used when nobody sets it (ratio parameters). */
        public double fallback() {
            return fallback;
        }

        /** 0xRRGGBB used when nobody sets it (color parameters). */
        public int fallbackColor() {
            return fallbackColor;
        }
    }

    public Optional<Double> value(Param p) {
        return Optional.ofNullable(values.get(p));
    }

    public Optional<Integer> color(Param p) {
        return Optional.ofNullable(colors.get(p));
    }

    /** Particle scale for shader viewers. */
    public double particleScale() {
        Double p = particles;
        return p == null ? DEFAULT_PARTICLES : p;
    }

    /** Crossfade ticks. */
    public int blendTicks() {
        Integer b = blend;
        return b == null ? DEFAULT_BLEND : b;
    }

    /**
     * Parses a {@code shader:} map.
     *
     * @param region true for a region (style required, particles/blend allowed), false for a phase
     */
    static AmbienceShader parse(YamlNode node, boolean region) {
        Set<String> allowed = new HashSet<>();
        for (Param p : Param.values()) {
            allowed.add(p.key());
        }
        if (region) {
            allowed.addAll(Set.of("style", "particles", "blend"));
        }
        node.allowOnly(allowed);
        Style style = null;
        if (region) {
            style = node.require("style").flatMap(n -> n.asEnum(Style.class)).orElse(null);
        }
        Map<Param, Double> values = new EnumMap<>(Param.class);
        Map<Param, Integer> colors = new EnumMap<>(Param.class);
        for (Param p : Param.values()) {
            Optional<YamlNode> v = node.get(p.key());
            if (v.isEmpty()) {
                continue;
            }
            YamlNode n = v.get();
            if (p.color()) {
                String raw = n.asString();
                if (!COLOR.matcher(raw).matches()) {
                    n.error(p.key() + "는 #RRGGBB 형식이어야 합니다: " + raw);
                    continue;
                }
                colors.put(p, Integer.parseInt(raw.substring(1).toLowerCase(Locale.ROOT), 16));
            } else {
                double d = n.asDouble();
                if (d < 0 || d > 1) {
                    n.error(p.key() + "는 0~1 사이여야 합니다: " + d);
                    d = Math.clamp(d, 0.0, 1.0);
                }
                values.put(p, d);
            }
        }
        Double particles = null;
        Integer blend = null;
        if (region) {
            Optional<YamlNode> pn = node.get("particles");
            if (pn.isPresent()) {
                double d = pn.get().asDouble();
                if (d < 0 || d > 1) {
                    pn.get().error("particles는 0~1 사이여야 합니다: " + d);
                }
                particles = Math.clamp(d, 0.0, 1.0);
            }
            if (node.has("blend")) {
                blend = node.integer("blend", DEFAULT_BLEND, 1, 1200);
            }
        }
        return new AmbienceShader(style, values, colors, particles, blend);
    }
}
