package wiki.creeper.harbor.common.fx;

import java.util.EnumMap;
import java.util.Map;
import wiki.creeper.harbor.common.content.type.AmbienceDef;
import wiki.creeper.harbor.common.content.type.AmbienceShader;
import wiki.creeper.harbor.common.content.type.AmbienceShader.Param;

/**
 * Look vector of the ambience shader: every {@link Param} as channels (3 for a color, 0..1 each, 1
 * for a ratio), the math that resolves a region with its phases at a time of day, eases the shown
 * look toward it every tick, and encodes it into the {@link AmbienceSlots} block. No server API.
 */
public final class AmbienceLook {

    private static final Param[] PARAMS = Param.values();
    private static final Map<Param, Integer> OFFSET = new EnumMap<>(Param.class);

    /** Channels of a look vector. */
    public static final int CHANNELS;

    static {
        int n = 0;
        for (Param p : PARAMS) {
            OFFSET.put(p, n);
            n += p.color() ? 3 : 1;
        }
        CHANNELS = n;
    }

    /** Ratios that make the look visible: zero when fading in from or out to nothing. */
    private static final Param[] VISIBLE = {
        Param.SKY_BLEND, Param.FOG_DENSITY, Param.GRADE, Param.SHAFTS, Param.MIST, Param.GLOW
    };

    private AmbienceLook() {}

    private static int off(Param p) {
        Integer o = OFFSET.get(p);
        return o == null ? 0 : o;
    }

    /** The look of nobody setting anything. */
    public static double[] fallback() {
        double[] v = new double[CHANNELS];
        for (Param p : PARAMS) {
            if (p.color()) {
                putColor(v, p, p.fallbackColor());
            } else {
                v[off(p)] = p.fallback();
            }
        }
        return v;
    }

    /** A region's look at an overworld time: fallback, the region's values, then its phases. */
    public static double[] resolve(AmbienceDef def, long time) {
        double[] v = fallback();
        AmbienceShader region = def.shader();
        if (region != null) {
            blend(v, region, 1);
        }
        for (AmbienceDef.Phase phase : def.phases()) {
            AmbienceShader sh = phase.shader();
            double strength = phase.strength(time);
            if (sh != null && strength > 0) {
                blend(v, sh, strength);
            }
        }
        return v;
    }

    /** Moves the values the shader sets toward them by {@code strength} (0..1). */
    public static void blend(double[] v, AmbienceShader sh, double strength) {
        for (Param p : PARAMS) {
            int o = off(p);
            if (p.color()) {
                Integer c = sh.colors().get(p);
                if (c != null) {
                    double[] rgb = rgb(c);
                    for (int i = 0; i < 3; i++) {
                        v[o + i] += (rgb[i] - v[o + i]) * strength;
                    }
                }
            } else {
                Double d = sh.values().get(p);
                if (d != null) {
                    v[o] += (d - v[o]) * strength;
                }
            }
        }
    }

    /** The same look with nothing visible (colors kept, so a fade does not drift in hue). */
    public static double[] hidden(double[] v) {
        double[] out = v.clone();
        for (Param p : VISIBLE) {
            out[off(p)] = 0;
        }
        return out;
    }

    public static double get(double[] v, Param p) {
        return v[off(p)];
    }

    /**
     * Eases {@code shown} toward {@code target} by the fraction {@code k} (snapping tiny gaps).
     *
     * @return true when anything is still moving
     */
    public static boolean step(double[] shown, double[] target, double k) {
        boolean moving = false;
        for (int i = 0; i < shown.length; i++) {
            double d = target[i] - shown[i];
            if (Math.abs(d) < 0.002) {
                shown[i] = target[i];
            } else {
                shown[i] += d * k;
                moving = true;
            }
        }
        return moving;
    }

    /** Easing fraction per tick for a crossfade of {@code ticks} (about 98% done by then). */
    public static double rate(int ticks) {
        return 1 - Math.exp(-4.0 / Math.max(ticks, 1));
    }

    /**
     * Block values ({@link AmbienceSlots}, relative to {@link FxShared#AMB_BASE}).
     *
     * @param style current style id (0 = none)
     * @param prev previous style id (0 = none)
     * @param progress crossfade from prev to style (0..1)
     * @param dayOffset overworld day time minus the viewer's world game time (mod 24000)
     */
    public static int[] encode(double[] v, int style, int prev, double progress, int dayOffset) {
        int[] out = new int[AmbienceSlots.SIZE];
        out[AmbienceSlots.STYLE] = (style & 15) | ((prev & 15) << 4) | (unit(progress, 255) << 8);
        out[AmbienceSlots.DAY] = Math.floorMod(dayOffset, 24000);
        out[AmbienceSlots.SKY] = color565(v, Param.SKY_TINT);
        out[AmbienceSlots.FOG] = color565(v, Param.FOG_COLOR);
        out[AmbienceSlots.GRADE] = color565(v, Param.GRADE_COLOR);
        out[AmbienceSlots.WATER] = color565(v, Param.WATER_COLOR);
        out[AmbienceSlots.GLOW] = color565(v, Param.GLOW_COLOR);
        out[AmbienceSlots.FOG_PARAMS] =
                (unit(get(v, Param.FOG_DENSITY), 255) << 8)
                        | (unit(get(v, Param.FOG_HEIGHT), 15) << 4)
                        | unit(get(v, Param.SHAFTS), 15);
        out[AmbienceSlots.LOOK] =
                (unit(get(v, Param.SKY_BLEND), 255) << 8) | unit(get(v, Param.GRADE), 255);
        out[AmbienceSlots.PHASE] =
                (unit(get(v, Param.MIST), 255) << 8) | unit(get(v, Param.GLOW), 255);
        return out;
    }

    private static int unit(double x, int max) {
        return (int) Math.round(Math.clamp(x, 0.0, 1.0) * max);
    }

    private static int color565(double[] v, Param p) {
        int o = off(p);
        int r = unit(v[o], 255);
        int g = unit(v[o + 1], 255);
        int b = unit(v[o + 2], 255);
        return FxShared.rgb565((r << 16) | (g << 8) | b);
    }

    private static void putColor(double[] v, Param p, int rgb) {
        double[] c = rgb(rgb);
        System.arraycopy(c, 0, v, off(p), 3);
    }

    private static double[] rgb(int rgb) {
        return new double[] {
            ((rgb >> 16) & 0xFF) / 255.0, ((rgb >> 8) & 0xFF) / 255.0, (rgb & 0xFF) / 255.0
        };
    }
}
