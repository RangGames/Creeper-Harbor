package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.fishing.api.SessionState;

class TutorialStepTest {
    @Test
    void resumeFromStoryProgress() {
        assertEquals(
                TutorialStep.DEPART,
                TutorialStep.resolve(true, true, false, false, false, false, SessionState.IDLE));
        assertEquals(
                TutorialStep.INTRO,
                TutorialStep.resolve(false, false, false, false, false, false, SessionState.IDLE));
        assertEquals(
                TutorialStep.BAWI,
                TutorialStep.resolve(false, true, false, false, false, false, SessionState.IDLE));
        assertEquals(
                TutorialStep.HANSOL,
                TutorialStep.resolve(false, true, true, false, false, false, SessionState.IDLE));
    }

    @Test
    void guideTheActualFishingSession() {
        assertEquals(TutorialStep.CAST, afterStory(SessionState.IDLE, false));
        assertEquals(TutorialStep.WAIT, afterStory(SessionState.WAITING, false));
        assertEquals(TutorialStep.BITE, afterStory(SessionState.BITE, false));
        assertEquals(TutorialStep.REEL, afterStory(SessionState.MINIGAME, false));
        assertEquals(TutorialStep.CAST, afterStory(SessionState.RESULT, false));
        assertEquals(TutorialStep.SELL, afterStory(SessionState.IDLE, true));
        assertEquals(TutorialStep.REEL, afterStory(SessionState.MINIGAME, true));
        assertEquals(
                TutorialStep.DONE,
                TutorialStep.resolve(true, true, true, true, true, true, SessionState.IDLE));
    }

    private static TutorialStep afterStory(SessionState state, boolean caught) {
        return TutorialStep.resolve(false, true, true, true, caught, false, state);
    }
}
