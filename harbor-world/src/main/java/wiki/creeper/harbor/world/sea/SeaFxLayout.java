package wiki.creeper.harbor.world.sea;

import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.world.api.SeaEventType;

/**
 * Sea event block of the shared shader page ({@link FxShared#SEA_BASE}, {@link FxShared#SEA_SIZE}
 * slots) and the sea effect kinds. Mirrored as {@code SEA_<name>} in the pack's {@code
 * harbor:fx_sea.glsl} (checked by a test). No server API.
 *
 * <p>Slots: kind word (type, phase, direction, variant), strength (warn: progress toward the start;
 * active: how deep the viewer is in the event), anchor x y z (sea level), radius, RGB565 color,
 * stamp of the phase start.
 */
public final class SeaFxLayout {

    public static final int S_KIND = 0;
    public static final int S_STRENGTH = 1;
    public static final int S_X = 2;
    public static final int S_Y = 3;
    public static final int S_Z = 4;
    public static final int S_RADIUS = 5;
    public static final int S_COLOR = 6;
    public static final int S_START = 7;

    /** Kind word: type in bits 0-3, phase 4-5, direction 6-11 (64 steps), variant 12-15. */
    public static final int PHASE_SHIFT = 4;

    public static final int DIR_SHIFT = 6;
    public static final int DIR_STEPS = 64;
    public static final int VARIANT_SHIFT = 12;

    public static final int T_STORM = 1;
    public static final int T_GHOST = 2;
    public static final int T_MIGRATION = 3;
    public static final int T_TOURNAMENT = 4;
    public static final int T_SPECIAL = 5;

    public static final int P_WARN = 1;
    public static final int P_ACTIVE = 2;
    public static final int P_END = 3;

    /** Ghost ship variant bit: it sails clockwise. */
    public static final int V_REVERSE = 1;

    /** The END phase fades out over this many ticks; the block is cleared after it. */
    public static final int END_TICKS = 60;

    /** Ghost ship orbit: whole turns per 24000 ticks (whole, so the path wraps smoothly). */
    public static final int GHOST_TURNS = 12;

    /** Lightning bolt from aux blocks above the point down to it (style 1: forked). */
    public static final int K_BOLT = FxShared.K_SEA_FIRST;

    /** Scene flash (size = falloff distance, 0 = everywhere; style 1 = soft). */
    public static final int K_FLASH = FxShared.K_SEA_FIRST + 1;

    /** Ring wall shooting up from a circle on the water (size = radius, aux = height). */
    public static final int K_BURST = FxShared.K_SEA_FIRST + 2;

    private SeaFxLayout() {}

    public static int type(SeaEventType type) {
        return switch (type) {
            case STORM -> T_STORM;
            case GHOST_SHIP -> T_GHOST;
            case MIGRATION -> T_MIGRATION;
            case TOURNAMENT -> T_TOURNAMENT;
            case SPECIAL -> T_SPECIAL;
        };
    }

    /** Kind slot value. */
    public static int kind(int type, int phase, int dir, int variant) {
        return (type & 15)
                | ((phase & 3) << PHASE_SHIFT)
                | (Math.floorMod(dir, DIR_STEPS) << DIR_SHIFT)
                | ((variant & 15) << VARIANT_SHIFT);
    }

    /** Direction step as radians (0 = +Z, toward +X, like the effect table). */
    public static double dirRadians(int dir) {
        return Math.floorMod(dir, DIR_STEPS) * (Math.PI * 2) / DIR_STEPS;
    }

    /**
     * Ghost ship orbit angle at a stamp (same formula as {@code seaShipPos}): the ship sits at
     * anchor + radius × (sin a, cos a).
     */
    public static double shipAngle(int stamp, int dir, boolean reverse) {
        double turns = (double) stamp * GHOST_TURNS / 24000.0;
        turns -= Math.floor(turns);
        double sign = reverse ? -1 : 1;
        return Math.PI * 2 * turns * sign + dirRadians(dir);
    }
}
