package wiki.creeper.harbor.quest.logic;

import java.util.LinkedHashMap;
import wiki.creeper.harbor.common.content.type.Balance;

/** Proposed story-only rescue chances after the normal roll. */
public final class StoryLuck {
    private StoryLuck() {}

    /** Proposed pre-season schedule, scoped to story and job requirements only. */
    public static int previewWeek(Balance b, java.time.LocalDate day) {
        int start = b.integer("quest.preview_start_day", 0);
        if (start <= 0 || day.toEpochDay() < start) return 0;
        return Math.toIntExact(1 + (day.toEpochDay() - start) / 7);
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
