package wiki.creeper.harbor.npc.dialog.present;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BubbleInputTest {
    @Test
    void aHiddenAnswerCanOnlyBeRevealed() {
        for (int count = 1; count <= 9; count++) {
            for (boolean sneak : new boolean[] {false, true}) {
                assertEquals(new BubbleInput(0, false), BubbleInput.press(0, count, true, sneak));
            }
        }
    }

    @Test
    void everyReplyIsReachableWithoutChat() {
        for (int count = 2; count <= 30; count++) {
            int index = 0;
            for (int i = 0; i < count; i++) {
                assertEquals(
                        new BubbleInput(i, true), BubbleInput.press(index, count, false, true));
                var next = BubbleInput.press(index, count, false, false);
                assertFalse(next.confirm());
                index = next.index();
            }
            assertEquals(0, index);
        }
    }

    @Test
    void oneVisibleButtonOpensTheSummary() {
        assertEquals(new BubbleInput(0, true), BubbleInput.press(0, 1, false, false));
        assertThrows(IndexOutOfBoundsException.class, () -> BubbleInput.press(1, 1, false, true));
    }
}
