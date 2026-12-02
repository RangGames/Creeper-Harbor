package wiki.creeper.harbor.boss.logic;

import java.util.Arrays;

/**
 * Data the boss shader reads (boss page of the resource pack post effect {@code harbor:fx},
 * proposed). Uses no server API.
 *
 * <p>Every value is one 16-bit slot. A slot travels as one glyph of a text display that sits at the
 * viewer's eyes: the glyph color is {@code slot << 16 | value} and its text opacity is {@link
 * #OPACITY}. The pack's {@code core/text.vsh} moves such glyphs near the camera to a 2×2 pixel
 * square at {@code x = 2·slot} on the top edge of the screen, and the post effect reads them back.
 * Slots {@link #EXPORT_BASE}.. carry no value: the vertex shader fills them with the camera
 * matrices only it can see.
 *
 * <p>The slot numbers are mirrored in {@code harbor:fx_bus.glsl} (checked by a test).
 */
public final class FxBus {

    /** Text opacity marking bus glyphs (vanilla draws it nearly invisible). */
    public static final int OPACITY = 0x2B;

    /** Value of {@link #MAGIC}: the shader ignores the bus without it. */
    public static final int MAGIC_VALUE = 0xB0F5;

    /** Stamp meaning "never happened". */
    public static final int NEVER = 0xFFFF;

    /** Positions are sent in 1/32 block relative to the origin (±1024 blocks). */
    public static final int UNIT = 32;

    // ------------------------------------------------------------------ Global slots (per tick)

    public static final int MAGIC = 0;

    /** Arena origin block X (int32 as hi, lo). */
    public static final int ORIGIN_X = 1;

    public static final int ORIGIN_Y = 3;
    public static final int ORIGIN_Z = 5;
    public static final int BOSS_X = 7;
    public static final int BOSS_Y = 8;
    public static final int BOSS_Z = 9;

    /** Boss radius (1/32 block). */
    public static final int BOSS_SIZE = 10;

    public static final int FLAGS = 11;

    /** Boss HP ratio (0..65535). */
    public static final int HP = 12;

    /** Final tug-of-war tension (0..65535). */
    public static final int HEAT = 13;

    /** Ship durability ratio (0..65535). */
    public static final int HULL = 14;

    /** Viewer was hit (stamp, per viewer). */
    public static final int ST_HIT = 15;

    /** Viewer got mud in the face (stamp, per viewer). */
    public static final int ST_MUD = 16;

    public static final int ST_SHAKE = 17;

    /** Shake strength (0..65535 = 0..1). */
    public static final int SHAKE = 18;

    /** Phase change, enrage, tug start (stamp). */
    public static final int ST_PHASE = 19;

    public static final int ST_WEAK = 20;

    /** Theme colors (RGB565). */
    public static final int COLOR_A = 21;

    public static final int COLOR_B = 22;

    /** Boss heading (0..65535 = 0..2π, 0 = +Z, counter-clockwise seen from above = +X). */
    public static final int BOSS_YAW = 23;

    public static final int ST_ROAR = 24;

    /** Water surface height relative to the origin (1/32 block). */
    public static final int WATER_Y = 25;

    /** Arena radius (1/32 block). */
    public static final int ARENA_R = 26;

    /** Boss hit by a harpoon (stamp). */
    public static final int ST_BOSS_HIT = 27;

    /** Weak point hit (stamp). */
    public static final int ST_WEAK_HIT = 28;

    public static final int COLOR_WARN = 29;

    /** Screen color grade (0..65535 = 0..1). */
    public static final int GRADE = 30;

    /**
     * Update sequence of this viewer's globals (bumped when they change): the cache pass keeps the
     * previous globals and interpolates positions between updates, so the boss glides at frame
     * rate.
     */
    public static final int SEQ = 31;

    /** Number of global slots (they share one display). */
    public static final int GLOBALS = 32;

    // ------------------------------------------------------------------ Flags

    public static final int F_FIGHT = 1;
    public static final int F_WEAK = 1 << 1;
    public static final int F_TUG = 1 << 2;
    public static final int F_ENRAGED = 1 << 3;
    public static final int F_MIST = 1 << 4;
    public static final int F_AURA = 1 << 5;
    public static final int F_HOOK = 1 << 6;

    /** Presentation intensity (0 minimal … 2 full) in bits 8-9. */
    public static final int F_INTENSITY_SHIFT = 8;

    // ------------------------------------------------------------------ Effect slots

    public static final int FX_BASE = 32;
    public static final int FX_STRIDE = 10;
    public static final int FX_MAX = 8;

    /** Offsets in one effect. */
    public static final int FX_KIND = 0;

    public static final int FX_X = 1;
    public static final int FX_Z = 2;
    public static final int FX_Y = 3;

    /** Radius or half width (1/32 block). */
    public static final int FX_SIZE = 4;

    /** Ring inner radius, line length (1/32 block) or cone half angle (1/100 degree). */
    public static final int FX_AUX = 5;

    public static final int FX_DIR = 6;
    public static final int FX_START = 7;
    public static final int FX_TICKS = 8;
    public static final int FX_COLOR = 9;

    /** Effect kinds (low byte of FX_KIND, the high byte is the style). */
    public static final int K_CIRCLE = 1;

    public static final int K_RING = 2;
    public static final int K_LINE = 3;
    public static final int K_CONE = 4;

    /** Impact (FX_KIND bits 8-11 = impact style, 12-15 = shape kind). */
    public static final int K_IMPACT = 8;

    /** Telegraph styles (FX_KIND bits 8-11 of a telegraph). */
    public static final int T_DANGER = 0;

    public static final int T_MUD = 1;
    public static final int T_WATER = 2;
    public static final int T_SLASH = 3;
    public static final int T_STORM = 4;
    public static final int T_FROST = 5;
    public static final int T_INK = 6;
    public static final int T_LAVA = 7;
    public static final int T_VOID = 8;

    /** Impact styles. */
    public static final int I_SHOCK = 1;

    public static final int I_MUD = 2;
    public static final int I_WAVE = 3;
    public static final int I_SLASH = 4;
    public static final int I_BOLT = 5;
    public static final int I_SHATTER = 6;
    public static final int I_INK = 7;
    public static final int I_ERUPT = 8;
    public static final int I_NEBULA = 9;

    /**
     * Counter stage entered (proposed): an arena-wide surge of the new theme color rolls out from
     * the boss (impact kind, sized to the arena).
     */
    public static final int I_SURGE = 10;

    // ------------------------------------------------------------------ Hit feedback (proposed)

    /**
     * Harpoon hit points (two, written in turn so quick hits overlap): sent with the effects, the
     * shader draws a flash and sparks there.
     */
    public static final int IMPACT_BASE = 112;

    public static final int IMPACT_STRIDE = 6;
    public static final int IMPACT_MAX = 2;

    /** Offsets in one hit point: position (1/32 block, relative to the origin). */
    public static final int IM_X = 0;

    public static final int IM_Y = 1;
    public static final int IM_Z = 2;
    public static final int IM_START = 3;

    /** Hit kind (bits 0-3, {@code HIT_*}) and power 0..255 (bits 8-15). */
    public static final int IM_KIND = 4;

    /** Horizontal direction the hit travelled (angle like {@link #BOSS_YAW}). */
    public static final int IM_DIR = 5;

    public static final int HIT_NORMAL = 1;
    public static final int HIT_WEAK = 2;
    public static final int HIT_ARMOR = 3;
    public static final int HIT_BIG = 4;

    /** Heavy stagger (groggy start): impact frame and a long flash (stamp, shared). */
    public static final int ST_STAGGER = 124;

    /** End of the slots every viewer shares (effects, hit points, stagger). */
    public static final int SHARED_END = 125;

    /** This viewer's combo reached a new rank (stamp, per viewer). */
    public static final int ST_COMBO = 125;

    /** That rank (1 D … 6 SS, per viewer). */
    public static final int COMBO_TIER = 126;

    /** End of the slots the effects display carries before the camera export. */
    public static final int EFFECTS_END = 127;

    // ------------------------------------------------------------------ Prompts (proposed)

    /**
     * Per viewer prompt drawn by the overlay pass in place of a subtitle (QTE keys, dodge and pull
     * keys, danger, weak point, mud, fall). Past the camera export, carried by the effects display
     * like the combo slots.
     */
    public static final int PROMPT_BASE = 160;

    /** Kind (bits 0-3, {@code P_*}) and its argument (bits 4-15). */
    public static final int PR_KIND = 160;

    /** Stamp the prompt (or the current QTE input) started, and how many ticks it lasts. */
    public static final int PR_START = 161;

    public static final int PR_TICKS = 162;

    /** QTE keys: 3 bits each from bit 0 (1 W, 2 S, 3 A, 4 D, 5 space, 6 shift), up to 5. */
    public static final int PR_KEYS = 163;

    /**
     * QTE: current index (bits 0-2), key count (3-5), controls inverted (6), success of each judged
     * input (bits 8-12). Dodge and pull: 1 done right, 2 wrong key.
     */
    public static final int PR_STATE = 164;

    /** Stamp of the last judgment (pop). */
    public static final int PR_JUDGED = 165;

    public static final int PROMPT_END = 166;

    public static final int P_NONE = 0;
    public static final int P_QTE = 1;

    /** Captain dodging a charge, and following a pull: argument = key (1 A, 2 D). */
    public static final int P_DODGE = 2;

    public static final int P_PULL = 3;

    /** Pattern telegraph for a player holding a line: argument bit 0 = counterable. */
    public static final int P_WARN = 4;

    public static final int P_WEAK = 5;

    /** Mud on the line: argument 0 on your line, 1 your line snapped, 2 another line snapped. */
    public static final int P_SNAG = 6;

    public static final int P_FALL = 7;

    // ------------------------------------------------------------------ Camera export

    /** Slots the vertex shader fills: view-projection (16), camera block (3), camera offset (3). */
    public static final int EXPORT_BASE = 128;

    public static final int EXPORT_COUNT = 22;

    /** Highest slot + 1. */
    public static final int SLOTS = EXPORT_BASE + EXPORT_COUNT;

    private final int[] values = new int[EFFECTS_END];

    public FxBus() {
        Arrays.fill(values, 0);
        values[MAGIC] = MAGIC_VALUE;
        for (int s : new int[] {ST_HIT, ST_MUD, ST_SHAKE, ST_PHASE, ST_WEAK, ST_ROAR}) {
            values[s] = NEVER;
        }
        values[ST_BOSS_HIT] = NEVER;
        values[ST_WEAK_HIT] = NEVER;
        for (int i = 0; i < IMPACT_MAX; i++) {
            values[IMPACT_BASE + i * IMPACT_STRIDE + IM_START] = NEVER;
        }
        values[ST_STAGGER] = NEVER;
        values[ST_COMBO] = NEVER;
    }

    /** Sets a 16-bit slot. */
    public void set(int slot, int value) {
        values[slot] = value & 0xFFFF;
    }

    public int get(int slot) {
        return values[slot];
    }

    /** Sets an int32 split over two slots (hi, lo). */
    public void setInt(int slot, int value) {
        values[slot] = (value >>> 16) & 0xFFFF;
        values[slot + 1] = value & 0xFFFF;
    }

    /** Copy of all slots (0 .. {@link #EFFECTS_END}). */
    public int[] snapshot() {
        return values.clone();
    }

    // ------------------------------------------------------------------ Encoding helpers

    /** Signed position in {@link #UNIT}ths, clamped to int16. */
    public static int pos(double blocks) {
        long v = Math.round(blocks * UNIT);
        return Math.clamp(v, Short.MIN_VALUE, Short.MAX_VALUE) & 0xFFFF;
    }

    /** Unsigned length in {@link #UNIT}ths. */
    public static int len(double blocks) {
        long v = Math.round(blocks * UNIT);
        return Math.clamp(v, 0, 0xFFFF);
    }

    /** 0..1 as 0..65535. */
    public static int ratio(double r) {
        return (int) Math.round(Math.clamp(r, 0.0, 1.0) * 0xFFFF);
    }

    /** Angle (radians, any range) as 0..65535. */
    public static int angle(double radians) {
        double turns = radians / (Math.PI * 2);
        turns -= Math.floor(turns);
        return (int) Math.round(turns * 65536) & 0xFFFF;
    }

    /** RGB888 → RGB565. */
    public static int rgb565(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3);
    }

    /**
     * Stamp of a world game time: the shader compares it with {@code GameTime} (client game time
     * mod 24000 with the partial tick).
     */
    public static int stamp(long gameTime) {
        return (int) Math.floorMod(gameTime, 24000L);
    }

    /** Glyph color carrying a slot value. */
    public static int glyph(int slot, int value) {
        if (slot < 0 || slot > 255) {
            throw new IllegalArgumentException("slot 0~255: " + slot);
        }
        return (slot << 16) | (value & 0xFFFF);
    }

    /** First slot of effect i. */
    public static int fx(int index) {
        if (index < 0 || index >= FX_MAX) {
            throw new IllegalArgumentException("effect 0~" + (FX_MAX - 1) + ": " + index);
        }
        return FX_BASE + index * FX_STRIDE;
    }
}
