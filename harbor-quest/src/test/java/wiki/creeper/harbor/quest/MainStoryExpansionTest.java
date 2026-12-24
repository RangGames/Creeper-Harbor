package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.ChronicleDef;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Repeat;
import wiki.creeper.harbor.quest.content.Requires;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.StoryLuck;

class MainStoryExpansionTest {
    private static ContentSnapshot data;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        data = loader.load(Path.of("../content")).orThrow();
    }

    private static QuestDef mainQuest(String name) {
        return data.get(QuestDef.TYPE, HarborId.parse("quest/main/" + name)).orElseThrow();
    }

    @Test
    void oneShortInvestigationBeforeEachFinalKeepsTheOriginalQuestGiverAndChapterReward() {
        var chronicle = data.single(ChronicleDef.TYPE);
        var experience = List.of(70L, 300L, 750L, 1800L, 3000L, 5000L, 6500L);
        for (int chapter = 1; chapter <= 7; chapter++) {
            var id = chronicle.chapter(chapter).orElseThrow().finalQuest();
            var finale = data.get(QuestDef.TYPE, id.id()).orElseThrow();
            var before = finale.requires().quests();
            assertEquals(1, before.size());
            var q = data.get(QuestDef.TYPE, before.getFirst().id()).orElseThrow();
            assertTrue(q.main());
            assertEquals(chapter, q.chapter());
            assertEquals(Repeat.NONE, q.repeat());
            assertFalse(q.abandonable());
            assertEquals(
                    List.of(new Requires.FlagCond(id.id().path(), false, true)),
                    q.requires().flags());
            assertNotNull(q.startNpc());
            assertEquals(finale.startNpc(), q.startNpc());
            assertEquals(finale.startNpc(), q.endNpc());
            assertEquals(experience.get(chapter - 1).longValue(), q.rewards().exp());
            assertTrue(q.rewards().flags().isEmpty());
            assertNull(q.rewards().chronicle());
            assertNotNull(finale.rewards().chronicle());
            assertTrue(q.objectives().size() >= 2 && q.objectives().size() <= 3);
            for (var o : q.objectives()) {
                assertTrue(List.of("talk", "visit", "use_item").contains(o.type()));
                assertNull(o.node());
                assertEquals(1, o.count());
                if (o.type().equals("use_item")) {
                    assertEquals(HarborId.parse("item/tool/telescope"), o.target().id());
                } else {
                    assertNotNull(o.waypoint());
                }
            }
        }
    }

    @Test
    void raisedGoalsKeepPartialCountsAndNeverSendPlayersBackFromLaterStepsOrTurnIn() {
        record Change(String quest, String key, int previous) {}
        for (var change :
                List.of(
                        new Change("ch1_frayed_rope", "sift", 3),
                        new Change("ch2_swamp_path", "survey", 4),
                        new Change("ch3_coral_invite", "survey", 5),
                        new Change("ch4_into_the_nether", "lava_fish", 5),
                        new Change("ch5_northern_hunter", "survey", 5),
                        new Change("ch6_trench_scholar", "survey", 6),
                        new Change("ch7_void_whale", "void_fish", 3))) {
            var q = mainQuest(change.quest());
            var steps = q.objectives();
            var goal = steps.get(1);
            assertEquals(change.key(), goal.key());
            assertEquals(change.previous() + 1, goal.count());
            var saved = Progress.start(0, "once", Progress.Snapshot.NONE, 42);
            var counts = new LinkedHashMap<String, Integer>();
            counts.put(steps.getFirst().key(), 1);
            counts.put(goal.key(), change.previous() - 1);
            var partial = QuestMachine.migrate(q, saved.withCounts(counts, 1));
            assertEquals(change.previous() - 1, partial.count(goal.key()));
            var current = QuestMachine.add(q, partial, goal.key(), 1).progress();
            assertEquals(List.of(goal), QuestMachine.current(q, current));
            assertEquals(current, QuestMachine.migrate(q, current));

            counts.put(goal.key(), change.previous());
            var passed = QuestMachine.migrate(q, saved.withCounts(counts, 2));
            assertEquals(goal.count(), passed.count(goal.key()));
            assertEquals(2, passed.index());
            for (var o : steps) {
                if (o.tracked() && !o.equals(goal)) counts.put(o.key(), o.count());
            }
            var earned = saved.withCounts(counts, steps.size()).withPaid(Progress.PAID_GRANT);
            var moved = QuestMachine.migrate(q, Progress.fromJson(earned.toJson()), true);
            assertEquals(
                    QuestState.READY,
                    QuestMachine.afterProgress(QuestState.READY, QuestMachine.ready(q, moved)));
            assertEquals(earned.paid(), moved.paid());
            assertEquals(moved, QuestMachine.migrate(q, moved, true));
        }
    }

    @Test
    void targetedFishingKeepsBothBiteAndDeliveryCounters() {
        var saved = Progress.start(0, "once", Progress.Snapshot.NONE, 0);
        var bites = StoryLuck.key("seabream", 2);
        var fishing = saved.withCounts(Map.of("ruins", 1, "seabream", 2, bites, 14), 1);
        var q = mainQuest("ch6_palace_ruins");
        var moved = QuestMachine.migrate(q, Progress.fromJson(fishing.toJson()));
        assertEquals(fishing.counts(), moved.counts());
        assertEquals("seabream", QuestMachine.current(q, moved).getFirst().key());
        var delivery = saved.withCounts(Map.of("@landed/shad", 2, StoryLuck.key("shad", 2), 14), 0);
        assertEquals(
                delivery.counts(),
                QuestMachine.migrate(mainQuest("ch1_harbor_rebuild"), delivery).counts());
    }
}
