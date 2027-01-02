package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;

class VoyageGuidesTest {
    @Test
    void guidanceUsesTheCurrentStageEvenWhenAnotherQuestIsSelected() {
        assertEquals(NpcId.parse("npc/reo"), TutorialStep.MEET.destination());
        assertEquals(NpcId.parse("npc/reo"), TutorialStep.TOOLS.destination());
        assertEquals(NpcId.parse("npc/bawi"), TutorialStep.BAWI.destination());
        assertEquals(NpcId.parse("npc/hansol"), TutorialStep.HANSOL.destination());
        for (var step :
                List.of(
                        TutorialStep.WEAR,
                        TutorialStep.DEPART,
                        TutorialStep.INTRO,
                        TutorialStep.CAST,
                        TutorialStep.WAIT,
                        TutorialStep.BITE,
                        TutorialStep.REEL,
                        TutorialStep.SELL,
                        TutorialStep.DONE)) assertNull(step.destination());
    }

    @Test
    void directionChangesWithoutMovementAndReturnsAfterSuspension() {
        var guide = new VoyageGuides.Guide();
        var ahead = Component.text("↑ 12m");
        assertTrue(guide.needsHint(ahead, 1));
        guide.sentHint(ahead, 10);
        assertFalse(guide.needsHint(ahead, 2));
        assertTrue(guide.needsHint(Component.text("← 12m"), 2));
        assertTrue(guide.needsHint(Component.text("↑ 10m"), 2));
        assertTrue(guide.needsHint(ahead, 10));
        guide.clearHint();
        assertTrue(guide.needsHint(ahead, 3));
    }

    @Test
    void encounterSuppressionFollowsLiveMembershipWithoutResettingProgress() {
        var state = new VoyageGuides();
        UUID fighter = UUID.randomUUID();
        UUID bystander = UUID.randomUUID();
        var current = state.start(fighter, false);
        assertTrue(current.shouldPrompt(TutorialStep.BAWI));
        assertFalse(state.fighting(fighter));
        var members = new java.util.HashSet<UUID>();
        state.encounterCheck(members::contains);
        members.add(fighter);
        assertTrue(state.fighting(fighter));
        assertFalse(state.fighting(bystander));
        members.clear();
        assertFalse(state.fighting(fighter));
        assertSame(current, state.get(fighter));
        assertFalse(current.shouldPrompt(TutorialStep.BAWI));
        members.add(fighter);
        state.remove(fighter);
        assertTrue(state.fighting(fighter));
    }

    private static final QuestId DRIFT = QuestId.parse("quest/main/ch0_drift");
    private static final QuestId MEET = QuestId.parse("quest/region/reo_meet");
    private static final QuestId WEAR = QuestId.parse("quest/region/reo_wear");
    private static final QuestId TOOLS = QuestId.parse("quest/region/reo_tools");
    private static final QuestId NEXT = QuestId.parse("quest/main/ch1_first_cast");

    private final UUID player = UUID.randomUUID();
    private final VoyageGuides guides = new VoyageGuides();

    @Test
    void coversOnlyIntroQuestsEvenBeforeTheFirstHudTick() {
        UUID other = UUID.randomUUID();
        var pending = guides.start(player, true);
        for (QuestId quest : List.of(MEET, WEAR, TOOLS, DRIFT)) {
            assertTrue(guides.covers(player, quest));
            assertFalse(guides.covers(other, quest));
        }
        assertFalse(guides.covers(player, NEXT));
        assertFalse(guides.covers(player, QuestId.parse("quest/region/reo_other")));
        assertSame(pending, guides.start(player, false));
        assertFalse(pending.waiting);
        assertTrue(guides.covers(player, DRIFT));
    }

    @Test
    void explicitlyTrackingTheOutfitStillConfirmsDuringTheFirstVoyage() {
        assertTrue(guides.announceTracking(player, WEAR, true));
        guides.start(player, true);
        assertFalse(guides.announceTracking(player, WEAR, true));
        assertTrue(guides.announceTracking(player, WEAR, false));
        guides.start(player, false);
        assertTrue(guides.announceTracking(player, WEAR, false));
        assertTrue(guides.announceTracking(player, NEXT, true));
    }

    @Test
    void pauseRestoresNormalTrackingAndInvalidatesDelayedStart() {
        var pending = guides.start(player, true);
        guides.remove(player);
        assertFalse(guides.covers(player, MEET));
        assertFalse(guides.covers(player, DRIFT));
        assertTrue(guides.autoTrack(player, DRIFT, NEXT));
        assertNotSame(pending, guides.start(player, false));
        assertTrue(guides.covers(player, DRIFT));
        guides.clear();
        assertFalse(guides.covers(player, DRIFT));
    }

    @Test
    void guidedAcceptanceKeepsAnIndependentQuestSelected() {
        guides.start(player, false);
        assertFalse(guides.autoTrack(player, DRIFT, NEXT));
        assertFalse(guides.autoTrack(player, TOOLS, NEXT));
        assertTrue(guides.autoTrack(player, WEAR, MEET));
        assertTrue(guides.autoTrack(player, DRIFT, null));
        assertTrue(guides.autoTrack(player, NEXT, DRIFT));
    }

    @Test
    void dialogReplacesTheMatchingTipButKeepsLaterSteps() {
        var guide = guides.start(player, false);
        guide.dialogPrompt(TutorialStep.WEAR);
        assertFalse(guide.shouldPrompt(TutorialStep.WEAR));
        assertTrue(guide.shouldPrompt(TutorialStep.TOOLS));
        guide.dialogPrompt(TutorialStep.DEPART);
        assertFalse(guide.shouldPrompt(TutorialStep.DEPART));
    }

    @Test
    void reopeningGuideDoesNotRepeatChatOrNarrateFishingControls() {
        var guide = guides.start(player, false);
        assertTrue(guide.shouldPrompt(TutorialStep.MEET));
        assertFalse(guides.start(player, false).shouldPrompt(TutorialStep.MEET));
        assertTrue(guide.shouldPrompt(TutorialStep.WEAR));
        assertFalse(guide.shouldPrompt(TutorialStep.WAIT));
        assertFalse(guide.shouldPrompt(TutorialStep.BITE));
        assertFalse(guide.shouldPrompt(TutorialStep.REEL));
        guides.remove(player);
        assertTrue(guides.start(player, false).shouldPrompt(TutorialStep.WEAR));
    }

    @Test
    void blockedStartDoesNotSpendAnAttemptOrLoopAfterAnInterruptedScene() {
        var guide = guides.start(player, false);
        var intro = new TutorialStep.Display(TutorialStep.INTRO, TutorialStep.INTRO);
        assertFalse(guide.beginIntro(false, false));
        assertFalse(guide.beginIntro(true, true));
        assertTrue(guide.beginIntro(true, false));
        assertFalse(guide.beginIntro(true, false));
        guide.interruptIntro();
        assertFalse(guide.beginIntro(true, false));
        assertEquals(TutorialStep.RESUME, guide.display(intro).action());
        assertEquals(TutorialStep.DOCK, guide.display(intro.atDock()).action());
        assertEquals(1, guide.display(intro).completed());
        var guild = new TutorialStep.Display(TutorialStep.BAWI, TutorialStep.BAWI);
        assertEquals(guild, guide.display(guild));
        guide.resetIntro();
        assertEquals(intro, guide.display(intro));
        assertTrue(guide.beginIntro(true, false));
        assertFalse(guide.beginIntro(true, false));
    }
}
