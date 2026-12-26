package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static wiki.creeper.harbor.quest.QuestLogicTest.obj;
import static wiki.creeper.harbor.quest.QuestLogicTest.quest;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.logic.Cycles;
import wiki.creeper.harbor.quest.logic.JourneyRoutes;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;

class JourneyTest {
    @Test
    void chapterBoundariesAndFirstVisits() {
        for (String key :
                List.of(
                        "lesson_1_11_party",
                        "lesson_5_01_north",
                        "tale_frost_fjord_001",
                        "tale_void_sea_001",
                        "plaza_shop",
                        "ch4_logbook_2",
                        "lesson_")) assertEquals(0, JourneyRoutes.chapter(key), key);
        int n = 0;
        for (String key : List.of("harbor", "swamp", "coral_isles", "lava_lake")) {
            n++;
            for (String row : JourneyRoutes.stops(key))
                assertEquals(n, JourneyRoutes.chapter(row), row);
        }
        assertEquals(4, JourneyRoutes.chapter("tale_cinder_007"));
        assertEquals(4, JourneyRoutes.chapter("tale_lava_lake_100"));
        assertEquals(4, JourneyRoutes.chapter("lesson_4_17_wrist"));
        assertEquals(9, JourneyRoutes.INCOME.stream().distinct().count());
        for (var row : JourneyRoutes.INCOME) assertEquals(3, JourneyRoutes.chapter(row));
    }

    @Test
    void pagesStayInBoundsAsOffersDisappear() {
        assertEquals(1, JourneyRoutes.page("", 0));
        assertEquals(1, JourneyRoutes.page("-2", 2));
        assertEquals(1, JourneyRoutes.page("9999999999999", 2));
        assertEquals(1, JourneyRoutes.page("0", 5));
        assertEquals(2, JourneyRoutes.page("3", 2));
        assertEquals(4, JourneyRoutes.page("4", 5));
    }

    @Test
    void bothWatersRequiredInEitherOrderIncludingRejoin() {
        var q =
                quest(
                        QuestType.REGION,
                        ObjectiveMode.ALL,
                        obj("step1", "flag", "journey/moss_river", 1),
                        obj("step2", "flag", "journey/mushroom_bog", 1));
        for (String first : List.of("step1", "step2")) {
            String second = first.equals("step1") ? "step2" : "step1";
            var p = Progress.start(q.hash(), Cycles.ONCE, Progress.Snapshot.NONE, 0);
            var one = QuestMachine.set(q, p, first, 1).progress();
            assertFalse(QuestMachine.ready(q, one));
            assertFalse(QuestMachine.set(q, one, first, 1).changed());
            var again = QuestMachine.migrate(q, Progress.fromJson(one.toJson()), false);
            assertEquals(second, QuestMachine.current(q, again).getFirst().key());
            var done = QuestMachine.set(q, again, second, 1).progress();
            assertTrue(QuestMachine.ready(q, done));
            assertTrue(QuestMachine.current(q, done).isEmpty());
        }
    }

    @Test
    void replacingTapePreservesCompletedObjectivesAndPendingReport() {
        var tape = obj("step1", "craft", "item/tool/line_tape", 1);
        var talk = obj("step2", "talk", "npc/auctioneer", 1);
        var old = quest(QuestType.REGION, ObjectiveMode.SEQUENCE, tape, talk);
        var replacement =
                quest(
                        QuestType.REGION,
                        ObjectiveMode.SEQUENCE,
                        obj("step1", "flag", "journey/prices", 1),
                        talk);
        var p = Progress.start(old.hash(), Cycles.ONCE, Progress.Snapshot.NONE, 0);
        var halfway = QuestMachine.add(old, p, "step1", 1).progress();
        var now = QuestMachine.migrate(replacement, halfway, false);
        assertEquals(1, now.count("step1"));
        assertEquals("step2", QuestMachine.current(replacement, now).getFirst().key());
        var ready = QuestMachine.add(old, halfway, "step2", 1).progress();
        assertTrue(QuestMachine.ready(replacement, QuestMachine.migrate(replacement, ready, true)));
    }
}
