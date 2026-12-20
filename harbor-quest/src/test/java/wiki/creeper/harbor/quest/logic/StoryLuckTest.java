package wiki.creeper.harbor.quest.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Repeat;

class StoryLuckTest {
    private final Balance defaults = Balance.of(Map.of());

    @Test
    void regionalBitesStayProbabilisticUntilTheCap() {
        assertEquals(0.40, StoryLuck.regionalChance(defaults, false, 0, 3));
        assertEquals(0.65, StoryLuck.regionalChance(defaults, false, 1, 3));
        assertEquals(1, StoryLuck.regionalChance(defaults, false, 2, 3));
        assertEquals(0.30, StoryLuck.regionalChance(defaults, true, 3, 5));
        assertEquals(1, StoryLuck.regionalChance(defaults, true, 4, 5));
    }

    @Test
    void commonTargetAssistanceStartsImmediately() {
        assertEquals(0.30, StoryLuck.rescue(defaults, Grade.COMMON, 0));
        assertEquals(0.55, StoryLuck.rescue(defaults, Grade.COMMON, 1));
        assertEquals(1.0, StoryLuck.rescue(defaults, Grade.COMMON, 2));
        assertEquals(1.0, StoryLuck.rescue(defaults, Grade.COMMON, 3));
        assertEquals(0.0, StoryLuck.rescue(defaults, Grade.UNCOMMON, 2));
        assertEquals(15, StoryLuck.limit(defaults, Grade.UNCOMMON));
        assertEquals(3, StoryLuck.limit(defaults, Grade.COMMON));
    }

    @Test
    void regionScopeExcludesFarmingAndHighGrades() {
        for (QuestType type : QuestType.values()) {
            boolean expected =
                    type == QuestType.MAIN || type == QuestType.JOB || type == QuestType.REGION;
            assertEquals(expected, StoryLuck.supports(type, Repeat.NONE, Grade.COMMON));
            assertFalse(StoryLuck.supports(type, Repeat.NONE, Grade.LEGENDARY));
            assertFalse(StoryLuck.supports(type, Repeat.NONE, Grade.MYTHIC));
        }
        assertFalse(StoryLuck.supports(QuestType.REGION, Repeat.DAILY, Grade.COMMON));
        assertFalse(StoryLuck.supports(QuestType.REGION, Repeat.NONE, Grade.UNCOMMON));
        assertTrue(StoryLuck.supports(QuestType.MAIN, Repeat.NONE, Grade.UNCOMMON));
    }

    @Test
    void multipleQuestsRespectTrackingAndKeepStoryPriority() {
        int main = StoryLuck.priority(false, QuestType.MAIN, true);
        int region = StoryLuck.priority(false, QuestType.REGION, false);
        assertTrue(StoryLuck.priority(true, QuestType.REGION, true) < main);
        assertTrue(main < region);
        assertTrue(region < StoryLuck.priority(false, QuestType.REGION, true));
    }

    @Test
    void commonBudgetSurvivesReconnectPerFish() {
        var p = Progress.start(1, "once", Progress.Snapshot.NONE, 1);
        int limit = StoryLuck.limit(defaults, Grade.COMMON);
        for (int caught = 0; caught < 5; caught++) {
            String key = StoryLuck.key("goby", caught);
            assertEquals(0, p.count(key));
            for (int n = 0; n < 5; n++) p = StoryLuck.increment(p, key, limit);
            p = Progress.fromJson(p.toJson());
            assertEquals(3, p.count(key));
            assertEquals(1.0, StoryLuck.rescue(defaults, Grade.COMMON, p.count(key)));
            assertEquals(0, p.count("goby"));
        }
    }

    @Test
    void thresholds() {
        assertEquals(0.0, StoryLuck.rescue(defaults, 4));
        assertEquals(0.15, StoryLuck.rescue(defaults, 5));
        assertEquals(0.15, StoryLuck.rescue(defaults, 9));
        assertEquals(0.30, StoryLuck.rescue(defaults, 10));
        assertEquals(0.30, StoryLuck.rescue(defaults, 13));
        assertEquals(1.0, StoryLuck.rescue(defaults, 14));
        assertEquals(1.0, StoryLuck.rescue(defaults, 15));
    }

    @Test
    void cappedBitesSurviveSaveAndDoNotCompleteObjectives() {
        var p = Progress.start(1, "once", Progress.Snapshot.NONE, 1);
        String key = StoryLuck.key("hairtail", 0);
        for (int i = 0; i < 20; i++) p = StoryLuck.increment(p, key, 15);
        var restored = Progress.fromJson(p.toJson());
        assertEquals(p, restored);
        assertEquals(0, restored.index());
        assertEquals(15, restored.count(key));
        assertEquals(0, restored.count("hairtail"));
        assertEquals(0, restored.count(StoryLuck.key("hairtail", 1)));
    }

    @Test
    void previewUsesGameDays() {
        var start = LocalDate.of(2026, 12, 17);
        var b = Balance.of(Map.of("quest.preview_start_day", Long.toString(start.toEpochDay())));
        assertEquals(0, StoryLuck.previewWeek(defaults, start));
        assertEquals(0, StoryLuck.previewWeek(b, start.minusDays(1)));
        assertEquals(1, StoryLuck.previewWeek(b, start.plusDays(6)));
        assertEquals(2, StoryLuck.previewWeek(b, start.plusDays(7)));
        assertEquals(4, StoryLuck.previewWeek(b, start.plusDays(21)));
        assertEquals(6, StoryLuck.previewWeek(b, start.plusDays(35)));
    }
}
