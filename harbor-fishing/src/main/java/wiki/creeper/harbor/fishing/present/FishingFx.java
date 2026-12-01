package wiki.creeper.harbor.fishing.present;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.model.Grade;

/**
 * Fishing part of the shared shader page (Core FxService, Common {@link FxShared}): slot offsets of
 * the fishing block ({@link FxShared#FISH_BASE} + {@code FI_*}), the fishing effect kinds ({@code
 * FK_*}, inside {@link FxShared#K_FISHING_FIRST}..{@link FxShared#K_FISHING_LAST}) and the
 * encodings of the HUD fishing gauge and result card. Every {@code int} constant is mirrored as a
 * {@code const int} of the same name in the pack's {@code harbor:fx_fishing.glsl} (checked by a
 * test). Uses no server API (proposed).
 */
public final class FishingFx {

    // ------------------------------------------------------------------ Block slots

    /** Phase, grade and flags (below). Never 0 while a cast is live. */
    public static final int FI_STATE = 0;

    /** Bobber position (3 slots). */
    public static final int FI_BOBBER = 1;

    /** Fish (shadow) position under the surface (3 slots). */
    public static final int FI_FISH = 4;

    /**
     * High byte heading (0..255 = 0..2π, 0 = +Z toward +X), low byte length ({@link #FI_LEN_UNIT}).
     */
    public static final int FI_SHAPE = 7;

    /** RGB565 grade color (preset mark_color). */
    public static final int FI_COLOR = 8;

    /** Stamp of the current phase start. */
    public static final int FI_STAMP = 9;

    public static final int FI_PHASE_MASK = 7;
    public static final int FI_PHASE_WAIT = 1;
    public static final int FI_PHASE_BITE = 2;
    public static final int FI_PHASE_FIGHT = 3;
    public static final int FI_GRADE_SHIFT = 3;
    public static final int FI_GRADE_MASK = 7;

    /** The shadow shows its grade color (feature_shadow_grade skill). */
    public static final int FI_TINT = 1 << 6;

    public static final int FI_PATTERN_SHIFT = 8;
    public static final int FI_PATTERN_MASK = 7;
    public static final int FI_REELING = 1 << 11;

    /** Legendary bite: dark sky and the ripple wave (preset flag sky). */
    public static final int FI_SKY = 1 << 12;

    /** A fish pattern is about to start. */
    public static final int FI_TELEGRAPH = 1 << 13;

    /**
     * The caster's landing skin + 1 (0 = none, proposed) in the spare state bits: bit 7 holds the
     * low bit, bits 14-15 the rest (the bobber rings take the skin's theme).
     */
    public static final int FI_SKIN_LOW = 1 << 7;

    public static final int FI_SKIN_HIGH_SHIFT = 14;

    /** Shape length unit: 1/16 block. */
    public static final int FI_LEN_UNIT = 16;

    public static final int FI_PAT_NONE = 0;
    public static final int FI_PAT_DASH = 1;
    public static final int FI_PAT_DIVE = 2;
    public static final int FI_PAT_JUMP = 3;
    public static final int FI_PAT_REST = 4;

    public static final int FI_GRADE_RARE = 2;
    public static final int FI_GRADE_LEGENDARY = 4;

    // ------------------------------------------------------------------ Effect kinds

    /** Water crown (landing, bite, catch, jump): size = radius, aux = height. */
    public static final int FK_SPLASH = 16;

    /** Catch light curtain with rising rings: size = radius, aux = height. */
    public static final int FK_HALO = 17;

    /** Measuring ruler: aux = length, dir = the side it faces. */
    public static final int FK_MEASURE = 18;

    public static final int FS_SPLASH_LAND = 0;
    public static final int FS_SPLASH_BITE = 1;
    public static final int FS_SPLASH_CATCH = 2;
    public static final int FS_SPLASH_JUMP = 3;
    public static final int FS_HALO_GOLD = 0;
    public static final int FS_HALO_RAINBOW = 1;

    // ------------------------------------------------------------------ HUD encodings

    /** H_FISH_STATE: reeling. */
    public static final int FH_REELING = 1;

    /** H_FISH_STATE: a pattern is about to start (the pattern bits hold it). */
    public static final int FH_TELEGRAPH = 1 << 1;

    /** H_FISH_STATE: fish direction (0 center, 1 left, 2 right) in bits 2-3. */
    public static final int FH_DIR_SHIFT = 2;

    public static final int FH_DIR_LEFT = 1;
    public static final int FH_DIR_RIGHT = 2;

    /** H_FISH_STATE: pattern ({@code FI_PAT_*}) in bits 4-7. */
    public static final int FH_PATTERN_SHIFT = 4;

    /** H_FISH_STATE: grade ordinal in bits 8-11 (matches FxShared). */
    public static final int FH_GRADE_SHIFT = 8;

    /** H_FISH_STATE: the player follows the fish direction. */
    public static final int FH_FOLLOWING = 1 << 12;

    /** H_CARD_KIND of a catch. H_CARD_VALUE is the size in mm. */
    public static final int FC_KIND_CATCH = 1;

    /** H_CARD_GRADE: grade ordinal bits 0-3, stars bits 4-7, first catch bit 8. */
    public static final int FC_STARS_SHIFT = 4;

    public static final int FC_FIRST = 1 << 8;

    private FishingFx() {}

    // ------------------------------------------------------------------ Encoders

    /** Grade code of the shader and the HUD: 0 common … 5 mythic. */
    public static int gradeCode(Grade grade) {
        return switch (grade) {
            case COMMON -> 0;
            case UNCOMMON -> 1;
            case RARE -> FI_GRADE_RARE;
            case EPIC -> 3;
            case LEGENDARY -> FI_GRADE_LEGENDARY;
            case MYTHIC -> 5;
        };
    }

    /** Pattern code of a minigame pattern name (DASH, DIVE, JUMP, REST; null = none). */
    public static int pattern(@Nullable String name) {
        if (name == null) {
            return FI_PAT_NONE;
        }
        return switch (name) {
            case "DASH" -> FI_PAT_DASH;
            case "DIVE" -> FI_PAT_DIVE;
            case "JUMP" -> FI_PAT_JUMP;
            case "REST" -> FI_PAT_REST;
            default -> FI_PAT_NONE;
        };
    }

    /** Block state slot value. */
    public static int state(
            int phase,
            Grade grade,
            boolean tint,
            int pattern,
            boolean reeling,
            boolean sky,
            boolean telegraph) {
        int v = phase & FI_PHASE_MASK;
        v |= (gradeCode(grade) & FI_GRADE_MASK) << FI_GRADE_SHIFT;
        v |= (pattern & FI_PATTERN_MASK) << FI_PATTERN_SHIFT;
        if (tint) {
            v |= FI_TINT;
        }
        if (reeling) {
            v |= FI_REELING;
        }
        if (sky) {
            v |= FI_SKY;
        }
        if (telegraph) {
            v |= FI_TELEGRAPH;
        }
        return v;
    }

    /** State bits of a landing skin (Common FxShared CT_*, -1 = none). */
    public static int skinBits(int skin) {
        if (skin < 0 || skin > 6) {
            return 0;
        }
        int v = skin + 1;
        return ((v & 1) != 0 ? FI_SKIN_LOW : 0) | ((v >> 1) << FI_SKIN_HIGH_SHIFT);
    }

    /** Shape slot value: heading (radians, 0 = +Z toward +X) and length in blocks. */
    public static int shape(double headingRadians, double lengthBlocks) {
        int heading = (FxShared.angle(headingRadians) >> 8) & 0xFF;
        int len = (int) Math.clamp(Math.round(lengthBlocks * FI_LEN_UNIT), 1L, 255L);
        return (heading << 8) | len;
    }

    /**
     * HUD gauge state slot value.
     *
     * @param direction 0 center, {@link #FH_DIR_LEFT} or {@link #FH_DIR_RIGHT}
     */
    public static int hudState(
            boolean reeling,
            boolean telegraph,
            int direction,
            int pattern,
            Grade grade,
            boolean following) {
        int v = (direction & 3) << FH_DIR_SHIFT;
        v |= (pattern & 0xF) << FH_PATTERN_SHIFT;
        v |= (gradeCode(grade) & 0xF) << FH_GRADE_SHIFT;
        if (reeling) {
            v |= FH_REELING;
        }
        if (telegraph) {
            v |= FH_TELEGRAPH;
        }
        if (following) {
            v |= FH_FOLLOWING;
        }
        return v;
    }

    /** Result card grade slot value. */
    public static int cardGrade(Grade grade, int stars, boolean first) {
        return cardGrade(grade, stars, first, 0);
    }

    /** Result card grade slot value with a number skin (Common FxShared CD_*, 0 = none). */
    public static int cardGrade(Grade grade, int stars, boolean first, int skin) {
        int v = (gradeCode(grade) & 0xF) | ((stars & 0xF) << FC_STARS_SHIFT);
        v |= (skin & FxShared.CARD_SKIN_MASK) << FxShared.CARD_SKIN_SHIFT;
        return first ? v | FC_FIRST : v;
    }

    /** Result card value: size in mm (0..65535). */
    public static int cardSize(double sizeCm) {
        return (int) Math.clamp(Math.round(sizeCm * 10), 0L, 0xFFFFL);
    }

    /** #RRGGBB → 0xRRGGBB (white on a bad value). */
    public static int rgb(@Nullable String hex) {
        if (hex == null || !hex.matches("#[0-9a-fA-F]{6}")) {
            return 0xFFFFFF;
        }
        return Integer.parseInt(hex.substring(1), 16);
    }
}
