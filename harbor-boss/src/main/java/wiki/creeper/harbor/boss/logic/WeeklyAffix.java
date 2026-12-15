package wiki.creeper.harbor.boss.logic;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.Locale;

/**
 * Weekly boss affix (proposed): one twist picked from the ISO week, the same for every boss fight
 * that week. Pure logic.
 */
public enum WeeklyAffix {
    /** Knockback ×1.5. */
    ROUGH_SEAS,
    /** Telegraphs show 20% later (shorter warning). */
    FOG,
    /** Normal parts are hard too (×0.7), weak points unchanged. */
    HARD_SCALES,
    /** The boss attacks more often (gap ×0.8), gold +20%. */
    HUNGER,
    /** The captain dodges charges with either side key. */
    TAILWIND;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The affix of the week containing {@code day}. */
    public static WeeklyAffix of(LocalDate day) {
        int week = day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        int year = day.get(IsoFields.WEEK_BASED_YEAR);
        // A fixed shuffle so consecutive weeks differ
        int i = Math.floorMod(week * 7 + year * 3, values().length);
        return values()[i];
    }

    public double knockbackMult() {
        return this == ROUGH_SEAS ? 1.5 : 1.0;
    }

    public double telegraphMult() {
        return this == FOG ? 0.8 : 1.0;
    }

    public double normalPartMult() {
        return this == HARD_SCALES ? 0.7 : 1.0;
    }

    public double gapMult() {
        return this == HUNGER ? 0.8 : 1.0;
    }

    public double goldMult() {
        return this == HUNGER ? 1.2 : 1.0;
    }

    public boolean easyDodge() {
        return this == TAILWIND;
    }
}
