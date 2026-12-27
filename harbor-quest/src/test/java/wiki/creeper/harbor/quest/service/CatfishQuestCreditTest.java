package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.quest.api.QuestState;

class CatfishQuestCreditTest {
    @Test
    void replaysOnlyForTheOriginalOpenAttempt() {
        assertTrue(CatfishQuestCredit.matches(QuestState.ACTIVE, 12345L, "12345"));
        assertFalse(CatfishQuestCredit.matches(QuestState.ACTIVE, 12346L, "12345"));
        assertFalse(CatfishQuestCredit.matches(QuestState.ACTIVE, 12345L, ""));
        assertFalse(CatfishQuestCredit.matches(QuestState.READY, 12345L, "12345"));
        assertFalse(CatfishQuestCredit.matches(QuestState.COMPLETED, 12345L, "12345"));
    }
}
