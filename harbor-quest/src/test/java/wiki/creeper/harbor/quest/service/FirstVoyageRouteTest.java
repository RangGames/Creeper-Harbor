package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.CatchFilter;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Requires;
import wiki.creeper.harbor.quest.content.Rewards;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;

class FirstVoyageRouteTest {
    private static Progress start(QuestDef def) {
        return Progress.start(def.hash(), "once", Progress.Snapshot.NONE, 1);
    }

    private static Progress completeObjective(QuestDef def, Progress saved, String key) {
        var step = QuestMachine.add(def, Progress.fromJson(saved.toJson()), key, 1);
        assertTrue(step.changed(), key);
        var restored = Progress.fromJson(step.progress().toJson());
        assertFalse(QuestMachine.add(def, restored, key, 1).changed(), key);
        return restored;
    }

    private static Rewards.ItemReward item(String name, int amount) {
        return new Rewards.ItemReward(ItemId.parse("item/" + name), amount);
    }

    @Test
    void lobbyStepsUsePermanentFlagsAndDeliverOneStarterKit() {
        var loader = new ContentLoader();
        loader.register(QuestDef.TYPE);
        loader.addCheck(QuestDef.TYPE, QuestContent.QUEST_CHECK);
        loader.addCheck(QuestDef.TYPE, QuestContent.objectiveTypes(Objective.BUILTIN));
        var data = loader.load(Path.of("../lobby-content")).orThrow();
        record Stop(String quest, String key, String before, String after) {}
        for (var stop :
                List.of(
                        new Stop("meet", "greet", "started", "met"),
                        new Stop("wear", "wear", "met", "dressed"),
                        new Stop("tools", "tools", "dressed", "supplied"))) {
            var id = QuestId.parse("quest/region/reo_" + stop.quest());
            var def = data.get(QuestDef.TYPE, id.id()).orElseThrow();
            assertTrue(ReoIntro.includes(id));
            assertTrue(def.lobby());
            assertFalse(def.abandonable());
            assertTrue(
                    def.requires()
                            .flags()
                            .contains(
                                    new Requires.FlagCond(
                                            "tutorial/reo_" + stop.before(), false, false)));
            assertTrue(
                    def.requires()
                            .flags()
                            .contains(
                                    new Requires.FlagCond(
                                            "tutorial/reo_" + stop.after(), false, true)));
            assertTrue(
                    def.requires()
                            .flags()
                            .contains(new Requires.FlagCond("tutorial/reo_supplied", false, true)));
            assertTrue(
                    def.rewards()
                            .flags()
                            .contains(
                                    new Rewards.FlagReward(
                                            "tutorial/reo_" + stop.after(), false, false)));
            if (!stop.quest().equals("wear")) assertEquals(ReoIntro.REO, def.endNpc());
            else assertEquals("flag", def.objectives().getFirst().type());
            if (stop.quest().equals("meet")) {
                for (var cosmetic : List.of("creeper_cap", "creeper_backpack", "creeper_flag")) {
                    assertTrue(
                            def.rewards()
                                    .flags()
                                    .contains(
                                            new Rewards.FlagReward(
                                                    "reward/" + cosmetic, false, false)));
                }
            }
            assertEquals(
                    stop.quest().equals("tools")
                            ? List.of(
                                    item("rod/apprentice_bamboo", 1),
                                    item("tool/rake", 1),
                                    item("tool/bugnet", 1))
                            : List.of(),
                    def.rewards().items());
            assertTrue(QuestMachine.ready(def, completeObjective(def, start(def), stop.key())));
        }
    }

    @Test
    void prologuePreservesObjectiveOrderAcrossSavesAndUnlocksThreeRodCatches() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        var data = loader.load(Path.of("../content")).orThrow();
        var drift = data.get(QuestDef.TYPE, FirstVoyage.DRIFT.id()).orElseThrow();
        assertEquals(Requires.NONE, drift.requires());
        assertEquals(NpcId.parse("npc/hansol"), drift.endNpc());
        assertEquals(TutorialStep.BAWI.destination().id(), drift.objectives().get(1).target().id());
        assertEquals(
                TutorialStep.HANSOL.destination().id(), drift.objectives().get(2).target().id());
        var fresh = start(drift);
        assertFalse(QuestMachine.add(drift, fresh, "meet_bawi", 1).changed());
        var beach = completeObjective(drift, fresh, "wake");
        assertFalse(QuestMachine.add(drift, beach, "report", 1).changed());
        var guild = completeObjective(drift, beach, "meet_bawi");
        assertFalse(QuestMachine.ready(drift, guild));
        var report = completeObjective(drift, guild, "report");
        assertTrue(
                QuestMachine.canTurnIn(
                        QuestMachine.afterProgress(
                                QuestState.ACTIVE, QuestMachine.ready(drift, report))));
        assertFalse(QuestMachine.canTurnIn(QuestState.COMPLETED));
        assertFalse(QuestMachine.canAccept(QuestState.COMPLETED, true));
        assertEquals(
                List.of(item("rod/apprentice_bamboo", 1), item("bait/earthworm", 20)),
                drift.rewards().items());
        assertEquals(300, drift.rewards().gold());
        assertEquals(40, drift.rewards().exp());
        var first =
                data.get(QuestDef.TYPE, QuestId.parse("quest/main/ch1_first_cast").id())
                        .orElseThrow();
        assertEquals(List.of(FirstVoyage.DRIFT), first.requires().quests());
        assertEquals(TutorialStep.BAWI.destination(), first.startNpc());
        var rod = first.objectives().getFirst();
        assertEquals(Target.Kind.ANY, rod.target().kind());
        assertEquals(CatchFilter.ROD, rod.source());
        assertEquals("catch", rod.type());
        assertEquals(3, rod.count());
        var two = QuestMachine.add(first, start(first), rod.key(), 2).progress();
        assertFalse(QuestMachine.ready(first, two));
        assertTrue(QuestMachine.ready(first, completeObjective(first, two, rod.key())));
        assertEquals(400, first.rewards().gold());
        assertEquals(80, first.rewards().exp());
    }

    @Test
    void guideHasTextForEveryAvailableActionAndCompletionState() {
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var messages = loader.load(Path.of("../content")).orThrow().single(Messages.TYPE);
        for (var step : TutorialStep.values()) {
            if (step == TutorialStep.DONE) continue;
            for (var group : List.of("goal", "action", "tip")) {
                if (group.equals("tip") && !new VoyageGuides.Guide().shouldPrompt(step)) continue;
                String key = "voyage." + group + "." + step.key();
                assertTrue(messages.get(key).filter(s -> !s.isBlank()).isPresent(), key);
            }
        }
        for (var key : List.of("complete", "complete_next", "paused", "interrupted", "done")) {
            assertTrue(messages.get("voyage." + key).isPresent(), key);
        }
    }
}
