package wiki.creeper.harbor.boss.instance;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.UUID;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.content.type.Balance;

/** Repeatable raid only. Scripted field fights use the story rules instead. */
record RaidGate(int level, int week, int currentWeek) {
    static final String CHAPTER = "story/ch6_done";
    static final String FINAL_QUEST = "quest/main/ch6_lord_wrath";

    static RaidGate from(Balance b, int season, int week, LocalDate gameDay) {
        // Use the same pre-season calendar as the chapter that grants access.
        int effective = week;
        if (season == 1 && week == 0) {
            int start = b.integer("quest.preview_start_day", 0);
            if (start > 0 && gameDay.toEpochDay() >= start) {
                effective = Math.toIntExact(1 + (gameDay.toEpochDay() - start) / 7);
            }
        }
        return new RaidGate(
                b.integer("boss.instance.min_level", 50),
                b.integer("boss.instance.min_week", 4),
                effective);
    }

    boolean eligible(int playerLevel, boolean hasChapter, boolean completedFinal) {
        return currentWeek >= week && playerLevel >= level && (hasChapter || completedFinal);
    }

    static boolean fits(BossDef.PartyRule rule, Collection<UUID> members) {
        return members.size() >= rule.min()
                && members.size() <= rule.max()
                && new HashSet<>(members).size() == members.size();
    }
}
