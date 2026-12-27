package wiki.creeper.harbor.quest.logic;

import java.time.LocalDate;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.quest.content.Repeat;

/**
 * Repeat cycle key (cycle in the progress JSON, quest_board.cycle). Daily = game date (daily reset
 * boundary), weekly = season and week. One-time quests use "once".
 */
public final class Cycles {

    public static final String ONCE = "once";

    private Cycles() {}

    public static String daily(LocalDate gameDay) {
        return "d" + gameDay;
    }

    public static String weekly(int season, int week) {
        return "w" + season + "-" + week;
    }

    /** The preview may last months. Week zero still rotates at the configured weekly reset. */
    public static String weekly(int season, int week, HarborTime time) {
        String key = weekly(season, week);
        return week == 0
                ? key + "." + time.nextWeeklyReset().minusWeeks(1).toInstant().toEpochMilli()
                : key;
    }

    /** Retain a legacy week-zero acceptance or completion for its actual week only. */
    public static boolean matches(String saved, String current, long recordedAt) {
        if (saved.equals(current)) return true;
        if (!saved.startsWith("w") || !saved.endsWith("-0") || !current.startsWith(saved + "."))
            return false;
        try {
            return recordedAt >= Long.parseLong(current.substring(saved.length() + 1));
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public static String of(Repeat repeat, LocalDate gameDay, int season, int week) {
        return switch (repeat) {
            case NONE -> ONCE;
            case DAILY -> daily(gameDay);
            case WEEKLY -> weekly(season, week);
        };
    }
}
