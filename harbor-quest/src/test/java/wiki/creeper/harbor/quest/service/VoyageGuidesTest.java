package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.QuestId;

class VoyageGuidesTest {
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
}
