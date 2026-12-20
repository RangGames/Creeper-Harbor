package wiki.creeper.harbor.quest.logic;

import java.util.LinkedHashMap;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Repeat;

/** Catch assistance for targeted quest objectives after a natural roll. */
public final class StoryLuck {
    private StoryLuck() {}

    /** Proposed pre-season schedule, scoped to story and job requirements only. */
    public static int previewWeek(Balance b, java.time.LocalDate day) {
        int start = b.integer("quest.preview_start_day", 0);
        if (start <= 0 || day.toEpochDay() < start) return 0;
        return Math.toIntExact(1 + (day.toEpochDay() - start) / 7);
    }

    public static boolean supports(QuestType type, Repeat repeat, Grade grade) {
        if (grade.isAtLeast(Grade.LEGENDARY)) return false;
        return type == QuestType.MAIN
                || type == QuestType.JOB
                || (type == QuestType.REGION && repeat == Repeat.NONE && grade == Grade.COMMON);
    }

    /** The tracked objective wins, then story steps, then catches before deliveries. */
    public static int priority(boolean tracked, QuestType type, boolean delivery) {
        if (tracked) return 0;
        if (type != QuestType.REGION) return 1;
        return delivery ? 3 : 2;
    }

    public static int limit(Balance b, Grade grade) {
        return grade == Grade.COMMON
                ? Math.clamp(b.integer("quest.story_luck.common_limit", 3), 1, 1000)
                : limit(b);
    }

    public static double rescue(Balance b, Grade grade, int bites) {
        if (grade != Grade.COMMON) return rescue(b, bites);
        if (bites >= limit(b, grade) - 1) return 1;
        return Math.clamp(
                bites == 0
                        ? b.number("quest.story_luck.common_first", 0.30)
                        : b.number("quest.story_luck.common_next", 0.55),
                0,
                1);
    }

    public static double regionalChance(Balance b, boolean perch, int bites, int limit) {
        if (bites >= limit - 1) return 1;
        if (perch) return Math.clamp(b.number("quest.story_luck.perch_chance", 0.30), 0, 1);
        return Math.clamp(
                bites == 0
                        ? b.number("quest.story_luck.goby_first", 0.4)
                        : b.number("quest.story_luck.goby_next", 0.65),
                0,
                1);
    }

    public static int limit(Balance b) {
        return Math.clamp(b.integer("quest.story_luck.limit", 15), 1, 1000);
    }

    public static double rescue(Balance b, int bites) {
        if (bites >= limit(b) - 1) return 1;
        if (bites >= b.integer("quest.story_luck.late", 10))
            return Math.clamp(b.number("quest.story_luck.late_chance", 0.30), 0, 1);
        if (bites >= b.integer("quest.story_luck.early", 5))
            return Math.clamp(b.number("quest.story_luck.early_chance", 0.15), 0, 1);
        return 0;
    }

    public static String key(String objective, int caught) {
        return "@bite/" + objective + "/" + caught;
    }

    public static Progress increment(Progress p, String key, int limit) {
        if (p.count(key) >= limit) return p;
        var counts = new LinkedHashMap<>(p.counts());
        counts.put(key, p.count(key) + 1);
        return p.withCounts(counts, p.index());
    }
}
