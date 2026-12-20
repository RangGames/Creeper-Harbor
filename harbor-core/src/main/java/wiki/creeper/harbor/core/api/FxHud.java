package wiki.creeper.harbor.core.api;

import wiki.creeper.harbor.common.fx.FxShared;

/**
 * Shader HUD conventions on top of the HUD block of {@link FxShared} (proposed): the slots past
 * {@code FxShared.H_FREE}, boss phases, result card kinds, gauge kinds and the damage trail timing.
 * The pack's {@code harbor:fx_hud.glsl} draws the widgets and mirrors every constant here as {@code
 * HUD_<NAME>} (checked by a test). Write the slots with {@link FxService.View} ({@code
 * slot(H_...)}), and turn widgets on with {@link FxService.View#widgets}.
 */
public final class FxHud {

    // ------------------------------------------------------------------ Extra slots (HUD offsets)

    /** Boss fight time left (seconds). */
    public static final int H_BOSS_TIME = 33;

    /** Threshold tick on the boss HP bar (ratio, 0 = none), e.g. the final tug HP. */
    public static final int H_BOSS_MARK = 34;

    /** Tug rounds: won (bits 0-3), lost (4-7), wins needed (8-11), losses allowed (12-15). */
    public static final int H_BOSS_TUG = 35;

    /** Ticks a combo stays alive after its last hit (the combo timer bar drains over it). */
    public static final int H_COMBO_WINDOW = 36;

    /** Damage of the last hit (popup under the combo). */
    public static final int H_COMBO_DAMAGE = 37;

    /** Stamp of the last rank change (badge pop). */
    public static final int H_COMBO_RANK_AT = 38;

    public static final int H_GUI_SCALE = 39;

    // ------------------------------------------------------------------ Boss state bits

    /** H_BOSS_STATE: segment count in bits 0-7, phase in 8-11. */
    public static final int STATE_ENRAGED = 1 << 12;

    public static final int STATE_WEAK = 1 << 13;

    public static final int PHASE_HOOK = 1;
    public static final int PHASE_FIGHT = 2;
    public static final int PHASE_TUG = 3;

    // ------------------------------------------------------------------ Timing

    /** The damage trail holds this many ticks after the last hit, then drains over TRAIL_TICKS. */
    public static final int TRAIL_DELAY = 8;

    public static final int TRAIL_TICKS = 14;

    // ------------------------------------------------------------------ Result card

    /** A card shows this many ticks from H_CARD_START (slide in, hold, slide out). */
    public static final int CARD_TICKS = 100;

    /**
     * Card kinds (H_CARD_KIND). Catch, record and new (Harbor-Fishing): H_CARD_VALUE = size in mm
     * (drawn as cm), H_CARD_GRADE = grade (bits 0-3), stars (4-7), {@link #CARD_FIRST}. Boss clear
     * and fail: H_CARD_VALUE = the player's damage, H_CARD_GRADE = best combo rank (1 D … 6 SS).
     */
    public static final int CARD_CATCH = 1;

    public static final int CARD_RECORD = 2;
    public static final int CARD_NEW = 3;
    public static final int CARD_BOSS = 4;
    public static final int CARD_FAIL = 5;

    /** H_CARD_GRADE bit of a fishing card: first catch of the species (NEW chip). */
    public static final int CARD_FIRST = 1 << 8;

    // ------------------------------------------------------------------ Player gauge kinds

    public static final int GAUGE_OXYGEN = 1;
    public static final int GAUGE_COLD = 2;
    public static final int GAUGE_HEAT = 3;
    public static final int GAUGE_STAMINA = 4;

    private FxHud() {}

    /** Absolute bus slot of a HUD offset ({@code FxShared.H_*} or {@code H_*} here). */
    public static int slot(int offset) {
        if (offset < 0 || offset >= FxShared.HUD_SIZE) {
            throw new IllegalArgumentException("HUD offset 0~" + (FxShared.HUD_SIZE - 1));
        }
        return FxShared.HUD_BASE + offset;
    }

    /** H_BOSS_STATE value. */
    public static int bossState(int segments, int phase, boolean enraged, boolean weak) {
        return Math.clamp(segments, 0, 255)
                | (Math.clamp(phase, 0, 15) << 8)
                | (enraged ? STATE_ENRAGED : 0)
                | (weak ? STATE_WEAK : 0);
    }

    /** H_BOSS_TUG value. */
    public static int tug(int won, int lost, int need, int lose) {
        return Math.clamp(won, 0, 15)
                | (Math.clamp(lost, 0, 15) << 4)
                | (Math.clamp(need, 0, 15) << 8)
                | (Math.clamp(lose, 0, 15) << 12);
    }

    /**
     * Server side of a damage trail bar (H_BOSS_TRAIL + H_BOSS_HIT): the shader holds the trail
     * {@link #TRAIL_DELAY} ticks after the hit stamp, then eases it down to the value. On each new
     * hit the trail is re-based on what the shader shows at that moment, so it never jumps.
     */
    public static final class Trail {
        private double value = 1.0;
        private double trail = 1.0;
        private long hitAt = Long.MIN_VALUE / 2;
        private boolean fresh = true;

        /**
         * Feeds the current ratio.
         *
         * @return true when this was a hit (the value dropped): stamp H_BOSS_HIT
         */
        public boolean update(double ratio, long gameTime) {
            double r = Math.clamp(ratio, 0.0, 1.0);
            if (fresh) {
                fresh = false;
                value = r;
                trail = r;
                return false;
            }
            boolean hit = r < value - 1e-6;
            if (hit) {
                trail = shown(gameTime);
                hitAt = gameTime;
            } else if (r > trail) {
                trail = r;
            }
            value = r;
            return hit;
        }

        /** Trail as the shader draws it at a time. */
        public double shown(long gameTime) {
            double age = gameTime - hitAt;
            double t = Math.clamp((age - TRAIL_DELAY) / (double) TRAIL_TICKS, 0.0, 1.0);
            double s = t * t * (3 - 2 * t);
            return Math.max(value, trail + (value - trail) * s);
        }

        /** Trail base to send (H_BOSS_TRAIL). */
        public double trail() {
            return trail;
        }

        /** Game time of the last hit. */
        public long hitAt() {
            return hitAt;
        }
    }
}
