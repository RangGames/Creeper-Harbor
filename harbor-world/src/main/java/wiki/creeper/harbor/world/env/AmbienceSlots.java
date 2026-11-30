package wiki.creeper.harbor.world.env;

import wiki.creeper.harbor.common.fx.FxShared;

/**
 * Slot layout of the region ambience block on the shared shader page ({@link FxShared#AMB_BASE},
 * {@link FxShared#AMB_SIZE} slots, proposed). Mirrored as {@code AMB_*} in the pack's {@code
 * harbor:fx_ambience.glsl} (checked by a test). Offsets are relative to {@link FxShared#AMB_BASE}.
 * No server API.
 */
public final class AmbienceSlots {

    /** Style (bits 0-3), previous style (bits 4-7), crossfade progress 0..255 (bits 8-15). */
    public static final int STYLE = 0;

    /**
     * Overworld day time minus the viewer's world game time (mod 24000): the shader adds it to its
     * game time clock to place the sun and moon.
     */
    public static final int DAY = 1;

    /** RGB565 colors. */
    public static final int SKY = 2;

    public static final int FOG = 3;
    public static final int GRADE = 4;
    public static final int WATER = 5;
    public static final int GLOW = 6;

    /** Fog density (bits 8-15), height falloff (bits 4-7), light shafts (bits 0-3). */
    public static final int FOG_PARAMS = 7;

    /** Sky blend (bits 8-15), grade strength (bits 0-7). */
    public static final int LOOK = 8;

    /** Mist (bits 8-15), glow (bits 0-7). */
    public static final int PHASE = 9;

    /** Slots used. */
    public static final int SIZE = 10;

    private AmbienceSlots() {}
}
