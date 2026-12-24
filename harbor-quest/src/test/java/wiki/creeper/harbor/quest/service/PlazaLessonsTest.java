package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Requires;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;

class PlazaLessonsTest {
    @Test
    void optionalCountersFollowReoAndSurviveReload() {
        var loader = new ContentLoader();
        loader.register(QuestDef.TYPE);
        loader.addCheck(QuestDef.TYPE, QuestContent.QUEST_CHECK);
        loader.addCheck(QuestDef.TYPE, QuestContent.objectiveTypes(Objective.BUILTIN));
        var snapshot = loader.load(Path.of("../lobby-content")).orThrow();
        record Stop(String name, String next, String key, boolean paged, int slots) {}
        String previous = "";
        for (var stop :
                List.of(
                        new Stop("naru", "lua", "furniture", true, 54),
                        new Stop("lua", "mone", "pearl", true, 54),
                        new Stop("mone", "ian", "wardrobe", false, 18),
                        new Stop("ian", "ian", "pass", false, 45))) {
            var npc = NpcId.parse("npc/plaza_" + stop.name());
            var id = PlazaLessons.COUNTERS.get(npc);
            var def = snapshot.get(QuestDef.TYPE, id.id()).orElseThrow();
            assertTrue(def.lobby());
            assertTrue(def.abandonable());
            assertEquals(npc, def.startNpc());
            assertEquals(NpcId.parse("npc/plaza_" + stop.next()), def.endNpc());

            String done = "lobby/plaza/" + stop.name();
            var gates = new ArrayList<Requires.FlagCond>();
            gates.add(new Requires.FlagCond("tutorial/reo_supplied", false, false));
            if (!previous.isEmpty()) gates.add(new Requires.FlagCond(previous, false, false));
            gates.add(new Requires.FlagCond(done, false, true));
            assertEquals(gates, def.requires().flags());
            assertTrue(def.requires().quests().isEmpty());
            assertEquals(
                    List.of(new Rewards.FlagReward(done, false, false)), def.rewards().flags());
            previous = done;

            var objective = def.objectives().getFirst();
            assertEquals("talk", objective.type());
            assertEquals(npc.id(), objective.target().id());
            assertEquals(stop.key(), objective.key());
            assertTrue(PlazaLessons.matches(objective, stop.paged(), stop.slots()));
            assertFalse(PlazaLessons.matches(objective, !stop.paged(), stop.slots()));
            var fresh = Progress.start(def.hash(), "once", Progress.Snapshot.NONE, 1);
            assertFalse(QuestMachine.ready(def, fresh));
            var step = QuestMachine.add(def, Progress.fromJson(fresh.toJson()), stop.key(), 1);
            var rejoined = Progress.fromJson(step.progress().toJson());
            assertTrue(QuestMachine.ready(def, rejoined));
            assertFalse(QuestMachine.add(def, rejoined, stop.key(), 1).changed());
        }
    }
}
