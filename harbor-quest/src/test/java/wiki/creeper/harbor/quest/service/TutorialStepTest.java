package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;

class TutorialStepTest {
    @Test
    void advanceLobbyGuideOnlyForEnrolledPlayers() {
        assertEquals(TutorialStep.DEPART, TutorialStep.lobby(false, false, false, false));
        assertEquals(TutorialStep.MEET, TutorialStep.lobby(true, false, false, false));
        assertEquals(TutorialStep.WEAR, TutorialStep.lobby(true, true, false, false));
        assertEquals(TutorialStep.TOOLS, TutorialStep.lobby(true, true, true, false));
        assertEquals(TutorialStep.DEPART, TutorialStep.lobby(true, true, true, true));
        assertEquals(TutorialStep.DEPART, TutorialStep.lobby(true, false, false, true));
    }

    private static QuestEntry drift(QuestState state, Map<String, Integer> counts) {
        var progress =
                Progress.start(1, "", Progress.Snapshot.NONE, 0).withCounts(counts, counts.size());
        return new QuestEntry(QuestId.parse("quest/main/ch0_drift"), 1, state, progress);
    }

    @Test
    void preparationOnlyAppliesBeforeTheStoryStarts() {
        for (var step :
                java.util.List.of(
                        TutorialStep.MEET,
                        TutorialStep.WEAR,
                        TutorialStep.TOOLS,
                        TutorialStep.DEPART)) {
            assertEquals(
                    new TutorialStep.Display(step, step),
                    TutorialStep.resolve(step, null, false, false, SessionState.IDLE));
        }
        assertEquals(
                TutorialStep.INTRO,
                TutorialStep.resolve(null, null, false, false, SessionState.IDLE).milestone());
    }

    @Test
    void returningToLobbyKeepsTheStoryMilestoneButOffersDeparture() {
        checkBoth(drift(QuestState.ACTIVE, Map.of()), false, TutorialStep.INTRO);
        checkBoth(drift(QuestState.ACTIVE, Map.of("wake", 1)), false, TutorialStep.BAWI);
        checkBoth(
                drift(QuestState.READY, Map.of("wake", 1, "meet_bawi", 1)),
                false,
                TutorialStep.HANSOL);
        checkBoth(drift(QuestState.COMPLETED, Map.of()), false, TutorialStep.CAST);
        checkBoth(drift(QuestState.COMPLETED, Map.of()), true, TutorialStep.SELL);
    }

    private static void checkBoth(QuestEntry entry, boolean caught, TutorialStep expected) {
        var play = TutorialStep.resolve(null, entry, caught, false, SessionState.IDLE);
        assertEquals(new TutorialStep.Display(expected, expected), play);
        for (var lobby : java.util.List.of(TutorialStep.DEPART, TutorialStep.MEET)) {
            var back = TutorialStep.resolve(lobby, entry, caught, false, SessionState.IDLE);
            assertEquals(play.milestone(), back.milestone());
            assertEquals(TutorialStep.DEPART, back.action());
        }
    }

    @Test
    void completedVoyageStaysDoneOnEitherServer() {
        var done = new TutorialStep.Display(TutorialStep.DONE, TutorialStep.DONE);
        assertEquals(
                done, TutorialStep.resolve(TutorialStep.MEET, null, true, true, SessionState.IDLE));
        assertEquals(done, TutorialStep.resolve(null, null, true, true, SessionState.IDLE));
    }

    @Test
    void fishingHintsDoNotRollBackTheSaleMilestone() {
        var entry = drift(QuestState.COMPLETED, Map.of());
        assertEquals(
                TutorialStep.WAIT,
                TutorialStep.resolve(null, entry, false, false, SessionState.WAITING).action());
        assertEquals(
                TutorialStep.BITE,
                TutorialStep.resolve(null, entry, false, false, SessionState.BITE).action());
        assertEquals(
                TutorialStep.REEL,
                TutorialStep.resolve(null, entry, false, false, SessionState.MINIGAME).action());
        assertEquals(
                TutorialStep.CAST,
                TutorialStep.resolve(null, entry, false, false, SessionState.RESULT).action());
        for (var state : SessionState.values()) {
            assertEquals(
                    new TutorialStep.Display(TutorialStep.SELL, TutorialStep.SELL),
                    TutorialStep.resolve(null, entry, true, false, state));
        }
    }

    @Test
    void dockUsesTheExitActionAndKeepsTheNumberOfFinishedMilestones() {
        assertTrue(TutorialStep.dedicatedDock("island", "island", "play"));
        assertFalse(TutorialStep.dedicatedDock("play", "island", "play"));
        assertFalse(TutorialStep.dedicatedDock("play", "play", "play"));
        var before =
                TutorialStep.resolve(TutorialStep.DEPART, null, false, false, SessionState.IDLE);
        assertEquals(0, before.atDock().completed());
        assertEquals(TutorialStep.DOCK, before.atDock().action());
        var fishing = drift(QuestState.COMPLETED, Map.of());
        var sale = TutorialStep.resolve(null, fishing, true, false, SessionState.IDLE).atDock();
        assertEquals(5, sale.completed());
        assertEquals(TutorialStep.SELL, sale.milestone());
        assertEquals(TutorialStep.DOCK, sale.action());
        var done = TutorialStep.resolve(null, fishing, true, true, SessionState.IDLE).atDock();
        assertEquals(6, done.completed());
        assertEquals(TutorialStep.DONE, done.action());
    }

    @Test
    void lateLobbyVisitCanFinishReosKitWithoutLosingTheHarborMilestone() {
        var fishing = drift(QuestState.COMPLETED, Map.of());
        for (var step : java.util.List.of(TutorialStep.WEAR, TutorialStep.TOOLS)) {
            var back = TutorialStep.resolve(step, fishing, false, false, SessionState.IDLE);
            assertEquals(TutorialStep.CAST, back.milestone());
            assertEquals(step, back.action());
            assertEquals(4, back.completed());
        }
    }

    @Test
    void guildGreetingOnlyReplacesTheDefaultDialogOnFirstProgress() {
        var wake = drift(QuestState.ACTIVE, Map.of("wake", 1));
        var guild = drift(QuestState.ACTIVE, Map.of("wake", 1, "meet_bawi", 1));
        assertTrue(TutorialStep.greetedGuild(wake, guild));
        assertFalse(TutorialStep.greetedGuild(null, guild));
        assertFalse(TutorialStep.greetedGuild(wake, null));
        assertFalse(TutorialStep.greetedGuild(guild, guild));
        assertFalse(TutorialStep.greetedGuild(wake, wake));
    }
}
