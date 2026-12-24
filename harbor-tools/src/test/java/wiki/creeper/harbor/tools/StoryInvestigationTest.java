package wiki.creeper.harbor.tools;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.CatchFacts;
import wiki.creeper.harbor.quest.logic.DeliverPlan;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;

class StoryInvestigationTest {
    private static ContentSnapshot data;

    @BeforeAll
    static void load() {
        data = HarborTools.loader().load(Path.of("../content")).orThrow();
    }

    private static QuestDef mainQuest(String name) {
        return data.get(QuestDef.TYPE, HarborId.parse("quest/main/" + name)).orElseThrow();
    }

    private static Progress start(QuestDef def) {
        return Progress.start(def.hash(), "once", Progress.Snapshot.NONE, 0);
    }

    @Test
    void investigationsLeadIntoTheOldStoryWithoutReopeningClearedChapters() {
        for (var chain :
                List.of(
                        List.of(
                                "ch1_harbor_rebuild",
                                "ch1_frayed_rope",
                                "ch1_claw_marks",
                                "ch1_wick_test",
                                "ch1_dark_lighthouse"),
                        List.of("ch2_swamp_path", "ch2_drowned_notes", "ch2_the_thing"),
                        List.of(
                                "ch2_the_thing",
                                "ch2_silent_supper",
                                "ch2_shell_mark",
                                "ch2_hermit_riddle"),
                        List.of("ch3_coral_invite", "ch3_reverse_chart", "ch3_first_fish_rite"),
                        List.of("ch3_first_fish_rite", "ch3_pinholes", "ch3_kept_promise"),
                        List.of("ch4_into_the_nether", "ch4_missing_cargo", "ch4_powder_depot"),
                        List.of("ch4_powder_depot", "ch4_carbon_copy", "ch4_logbook_2"),
                        List.of("ch5_ice_egg", "ch5_echoes", "ch5_keeper_nametag"),
                        List.of("ch5_keeper_nametag", "ch5_coat_cuff", "ch5_brothers_coat"),
                        List.of("ch6_trench_scholar", "ch6_soundings", "ch6_palace_ruins"),
                        List.of(
                                "ch6_sunken_crown",
                                "ch6_royal_seal",
                                "ch6_open_net",
                                "ch6_lord_wrath"),
                        List.of(
                                "ch7_void_whale",
                                "ch7_last_watch",
                                "ch7_last_line",
                                "ch7_sea_remembers"))) {
            var successor = mainQuest(chain.getLast());
            for (int i = 1; i < chain.size(); i++) {
                var q = mainQuest(chain.get(i));
                assertEquals(List.of(mainQuest(chain.get(i - 1)).id()), q.requires().quests());
                if (q.equals(successor)) continue;
                assertTrue(q.main());
                assertFalse(QuestData.EMPTY.pastInsertion(q));
                for (var state :
                        List.of(
                                QuestState.ACTIVE,
                                QuestState.READY,
                                QuestState.COMPLETING,
                                QuestState.COMPLETED)) {
                    var old =
                            QuestData.EMPTY.with(
                                    new QuestEntry(successor.id(), 1, state, start(successor)));
                    assertTrue(old.pastInsertion(q));
                }
                var progress = start(q);
                for (var o : q.objectives()) {
                    assertNotEquals("catch", o.type());
                    if (!o.tracked()) continue;
                    assertFalse(QuestMachine.ready(q, progress));
                    assertTrue(QuestMachine.current(q, progress).contains(o));
                    progress =
                            Progress.fromJson(
                                    QuestMachine.add(q, progress, o.key(), o.count())
                                            .progress()
                                            .toJson());
                    assertFalse(QuestMachine.add(q, progress, o.key(), 1).changed());
                }
                assertTrue(QuestMachine.ready(q, progress));
            }
        }
    }

    @Test
    void everyClueHasOneCorrectAnswerAndRetryRoutesFromEveryGreeting() {
        var messages = data.single(Messages.TYPE);
        int questions = 0;
        for (var q : data.all(QuestDef.TYPE).values()) {
            if (!q.main()) continue;
            for (var o : q.objectives()) {
                if (o.node() == null) continue;
                questions++;
                var npc = data.get(NpcDef.TYPE, o.target().id()).orElseThrow();
                var tree = data.get(DialogDef.TYPE, npc.dialog()).orElseThrow();
                for (var entry : tree.entries()) {
                    var greeting = tree.nodes().get(entry.node());
                    // Bawi introduces himself once before the service choices appear.
                    if (greeting.id().equals("first_meet")) {
                        assertEquals(1, greeting.options().size());
                        assertEquals("greet", greeting.options().getFirst().gotoNode());
                        greeting = tree.nodes().get("greet");
                    }
                    var opener =
                            greeting.options().stream()
                                    .filter(choice -> o.node().equals(choice.gotoNode()))
                                    .findFirst()
                                    .orElseThrow();
                    assertTrue(messages.get(opener.label()).isPresent());
                    var guard = opener.conditions().getFirst();
                    assertEquals("quest:state", guard.key());
                    assertEquals(q.id().id().path(), guard.args().string("quest").orElseThrow());
                    assertEquals("active", guard.args().string("state").orElseThrow());
                    assertEquals(o.key(), guard.args().string("objective").orElseThrow());
                }
                var question = tree.nodes().get(o.node());
                assertTrue(messages.get(question.pages().getFirst()).isPresent());
                int correct = 0;
                int retries = 0;
                for (var choice : question.options()) {
                    assertTrue(messages.get(choice.label()).isPresent());
                    if (choice.gotoNode() == null) continue;
                    var reply = tree.nodes().get(choice.gotoNode());
                    assertTrue(messages.get(reply.pages().getFirst()).isPresent());
                    if (choice.actions().stream().anyMatch(a -> a.key().equals("quest:talk")))
                        correct++;
                    else {
                        assertTrue(choice.actions().isEmpty());
                        assertTrue(
                                reply.options().stream()
                                        .anyMatch(back -> o.node().equals(back.gotoNode())));
                        retries++;
                    }
                }
                assertEquals(1, correct);
                assertEquals(2, retries);
            }
        }
        assertEquals(7, questions);
    }

    @Test
    void witnessesCanBeInterviewedInEitherOrderAndDeliveriesTakeOnlyOneItem() {
        var q = mainQuest("ch5_echoes");
        for (var first : List.of("hatch", "signal")) {
            var p = QuestMachine.add(q, start(q), first, 1).progress();
            assertEquals(1, p.count(first));
            assertFalse(QuestMachine.ready(q, p));
            assertEquals(1, QuestMachine.current(q, p).size());
        }
        for (var id : List.of("ch1_frayed_rope", "ch2_silent_supper")) {
            var tasks = mainQuest(id).objectives();
            assertFalse(DeliverPlan.plan(tasks, List.of()).ok());
            var item = new ItemId(tasks.getLast().target().id());
            var result =
                    DeliverPlan.plan(
                            tasks,
                            List.of(new DeliverPlan.Slot(0, CatchFacts.item(item), 3, false)));
            assertTrue(result.ok());
            assertEquals(1, result.take().get(0));
        }
    }
}
