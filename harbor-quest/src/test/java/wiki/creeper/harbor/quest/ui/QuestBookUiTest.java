package wiki.creeper.harbor.quest.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.quest.api.QuestState;

class QuestBookUiTest {
    @Test
    void completedActiveAvailableWithinFooter() {
        assertEquals(47, QuestBook.slot(QuestBook.Tab.COMPLETED));
        assertEquals(48, QuestBook.slot(QuestBook.Tab.ACTIVE));
        assertEquals(49, QuestBook.slot(QuestBook.Tab.AVAILABLE));
    }

    @Test
    void npcChoicesKeepHandInsFirst() {
        assertEquals(0, QuestDialogs.npcOrder(QuestState.READY));
        assertEquals(1, QuestDialogs.npcOrder(QuestState.ACTIVE));
        assertEquals(2, QuestDialogs.npcOrder(QuestState.AVAILABLE));
        assertEquals(3, QuestDialogs.npcOrder(QuestState.LOCKED));
    }
}
