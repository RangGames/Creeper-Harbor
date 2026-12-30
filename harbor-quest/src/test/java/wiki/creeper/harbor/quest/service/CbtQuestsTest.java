package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CbtQuestsTest {
    @Test
    void storyStopsAfterLogbookOnlyInBeta() {
        for (int i = 0; i <= 8; i++) {
            assertEquals(i <= 4, CbtQuests.visible(1, i, "story"));
            assertTrue(CbtQuests.visible(2, i, "story"));
        }
        assertTrue(CbtQuests.visible(1, 4, "ch4_logbook_2"));
    }

    @Test
    void secondaryContentDoesNotSkipTheBoundary() {
        for (String id :
                new String[] {
                    "second_advance",
                    "lesson_4_10_fair",
                    "lava_lake_special",
                    "tale_lava_lake_100",
                    "journey_flame"
                }) assertTrue(CbtQuests.visible(1, -1, id), id);
        for (String id :
                new String[] {
                    "third_advance",
                    "lesson_4_08_ice",
                    "lesson_5_02_page",
                    "frost_fjord_watch",
                    "tale_ash_trench_099",
                    "void_sea_exhibit"
                }) {
            assertFalse(CbtQuests.visible(1, -1, id), id);
            assertTrue(CbtQuests.visible(2, -1, id), id);
        }
    }
}
