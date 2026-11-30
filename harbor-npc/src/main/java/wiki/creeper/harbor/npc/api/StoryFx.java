package wiki.creeper.harbor.npc.api;

import wiki.creeper.harbor.common.fx.FxShared;

/**
 * Story moments on the shared shader page ({@link FxShared#STORY_BASE}, proposed): slot offsets and
 * the story effect kinds, mirrored in the pack's {@code harbor:fx_story.glsl} (checked by a test).
 * The block is split between two writers: Harbor-Quest owns the lighthouse slots ({@link #LIGHT} ..
 * {@link #BEAM}), Harbor-Npc the cutscene look ({@link #CUT}, {@link #GRADE}). Each writer only
 * zeroes its own slots (never {@code View.clear} on the whole block).
 */
public final class StoryFx {

    /** Lighthouse state (bits 0-1: 0 none, 1 dark, 2 lit) and strength (bits 8-15, 0..1). */
    public static final int LIGHT = FxShared.STORY_BASE;

    /** Lamp position (three slots, world position via View.setPos). */
    public static final int LAMP = FxShared.STORY_BASE + 1;

    /** RGB565 lamp color (beam color when lit, the dying glow when dark). */
    public static final int LIGHT_COLOR = FxShared.STORY_BASE + 4;

    /** Beam sweep period in ticks (bits 0-11), reach (bits 12-15: (n + 1) × 64 blocks). */
    public static final int BEAM = FxShared.STORY_BASE + 5;

    /**
     * Cutscene look: letterbox (bit 0), film grain (bits 1-4), vignette (bits 5-8), grade strength
     * (bits 9-12), each 0..15.
     */
    public static final int CUT = FxShared.STORY_BASE + 6;

    /** RGB565 color grade of the cutscene. */
    public static final int GRADE = FxShared.STORY_BASE + 7;

    public static final int LIGHT_NONE = 0;
    public static final int LIGHT_DARK = 1;
    public static final int LIGHT_LIT = 2;

    /**
     * Screen transition. Styles: {@link #FADE_IN} (from the color), {@link #FADE_OUT} (to the
     * color, held until the row ends), {@link #WIPE_IN}, {@link #WIPE_OUT} (slanted wipe), {@link
     * #FLASH} (white hot flash decaying).
     */
    public static final int K_FADE = FxShared.K_STORY_FIRST;

    /** Letterbox bars sliding in (style 0) or out (style 1). */
    public static final int K_BARS = FxShared.K_STORY_FIRST + 1;

    /**
     * Celebration screen moment (light rays behind the title, sparkles, title-safe vignette). Style
     * 0 chapter clear, 1 chronicle piece.
     */
    public static final int K_BEAT = FxShared.K_STORY_FIRST + 2;

    /** Lighthouse ignition burst at the lamp: size = light radius. */
    public static final int K_IGNITE = FxShared.K_STORY_FIRST + 3;

    /**
     * Faint light pillar with drifting sparkles (style 0 treasure site, 1 hidden spot): aux =
     * height. Rows are meant to be refreshed back to back (they crossfade over 3 ticks).
     */
    public static final int K_MARK = FxShared.K_STORY_FIRST + 4;

    public static final int FADE_IN = 0;
    public static final int FADE_OUT = 1;
    public static final int WIPE_IN = 2;
    public static final int WIPE_OUT = 3;
    public static final int FLASH = 4;

    private StoryFx() {}

    private static int nibble(double ratio) {
        return (int) Math.round(Math.clamp(ratio, 0.0, 1.0) * 15);
    }

    /** {@link #LIGHT} value. */
    public static int light(int state, double strength) {
        int s = (int) Math.round(Math.clamp(strength, 0.0, 1.0) * 255);
        return (s << 8) | (state & 3);
    }

    /** {@link #BEAM} value: period clamped to 1..4095 ticks, reach rounded to 64 .. 1024 blocks. */
    public static int beam(int periodTicks, double reachBlocks) {
        int n = Math.clamp(Math.round(reachBlocks / 64.0) - 1, 0, 15);
        return (n << 12) | Math.clamp(periodTicks, 1, 4095);
    }

    /** {@link #CUT} value. */
    public static int cut(boolean bars, double grain, double vignette, double grade) {
        return (bars ? 1 : 0) | nibble(grain) << 1 | nibble(vignette) << 5 | nibble(grade) << 9;
    }
}
