package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChoicePageTest {
    @Test
    void everyChoiceSurvivesPageBoundaries() {
        for (int size = 1; size <= 100; size++) {
            int seen = 0;
            for (int page = 0; seen < size; page++) {
                var layout = new ChoicePage(size, page);
                assertEquals(seen, layout.start());
                assertTrue(layout.count() > 0);
                int last = 8;
                for (int j = 0; j < layout.count(); j++) {
                    int slot = layout.slot(j);
                    assertTrue(slot > last && slot < (layout.rows() - 1) * 9);
                    last = slot;
                    seen++;
                }
            }
            assertEquals(size, seen);
        }
    }

    @Test
    void smallChoicesAreCenteredAndLeaveSpace() {
        assertEquals(13, new ChoicePage(1, 0).slot(0));
        var last = new ChoicePage(23, 1);
        assertEquals(3, last.rows());
        assertEquals(12, last.slot(0));
        assertEquals(14, last.slot(1));
    }
}
