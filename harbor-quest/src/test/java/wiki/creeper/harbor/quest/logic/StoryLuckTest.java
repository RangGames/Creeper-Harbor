package wiki.creeper.harbor.quest.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class StoryLuckTest {
    private final Balance defaults = Balance.of(Map.of());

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
