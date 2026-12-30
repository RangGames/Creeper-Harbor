package wiki.creeper.harbor.quest.service;

import java.util.regex.Pattern;
import wiki.creeper.harbor.fishing.api.CbtWaters;
import wiki.creeper.harbor.quest.content.QuestDef;

/** The closed beta is season 1. Keep the full catalog for validation and saved progress. */
final class CbtQuests {
    private CbtQuests() {}

    private static final Pattern LATE =
            Pattern.compile(
                    "(?:tale_)?(?:frost_fjord|ash_trench|void_sea)_.*|lesson_[5-8]_.*|lesson_4_08_ice|third_advance");

    static boolean visible(int season, int chapter, String name) {
        return !CbtWaters.beta(season) || (chapter <= 4 && !LATE.matcher(name).matches());
    }

    static boolean visible(int season, QuestDef def) {
        return visible(season, def.chapter(), def.id().id().name());
    }
}
