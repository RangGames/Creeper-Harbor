package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MenuGridTest {
    @Test
    void atlasUsesEveryColumnWithoutTouchingControls() {
        for (int i = 0; i < 36; i++) assertEquals(i + 9, MenuGrid.fish(i));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> MenuGrid.fish(36));
    }

    @Test
    void everyPagePreservesOrderAndLeavesTheNavigationBarFree() {
        for (int cols : new int[] {7, 9}) {
            int top = cols == 7 ? 1 : 0;
            for (int rows = 1; rows <= 5 - top; rows++) {
                for (int count = 1; count <= cols * rows + 1; count++) {
                    int prev = -1;
                    for (int i = 0; i < Math.min(count, cols * rows); i++) {
                        int slot = MenuGrid.slot(i, count, top, rows, cols);
                        assertTrue(slot > prev && slot >= top * 9 && slot < (top + rows) * 9);
                        assertTrue(slot % 9 >= top && slot % 9 < 9 - top);
                        prev = slot;
                    }
                }
            }
        }
        assertEquals(22, MenuGrid.slot(0, 1, 1, 4, 7));
    }

    @Test
    void showcasesHaveAGapBetweenEveryItemAndClearControls() {
        for (int i = 0; i < 16; i++) {
            int slot = MenuGrid.showcase(i);
            assertEquals(1 + i / 4, slot / 9);
            assertEquals(1 + 2 * (i % 4), slot % 9);
        }
    }
}
