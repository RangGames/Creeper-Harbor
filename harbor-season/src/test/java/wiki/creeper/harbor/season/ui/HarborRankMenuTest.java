package wiki.creeper.harbor.season.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class HarborRankMenuTest {
    @Test
    void allRanksAndButtonsAreReachable() {
        assertEquals(1, HarborRankMenu.pages(0));
        assertEquals(1, HarborRankMenu.pages(13));
        assertEquals(2, HarborRankMenu.pages(14));
        assertEquals(10, HarborRankMenu.pages(103));
        var cells = new HashSet<Integer>();
        for (int i = 0; i < 8; i++) {
            int slot = HarborRankMenu.tile(i);
            assertTrue(cells.add(slot));
            assertTrue(cells.add(slot + 9));
            assertTrue(slot + 9 < 36);
        }
        for (int page = 0; page < 10; page++) {
            cells.clear();
            for (int r = 1; r <= 100; r++) {
                if (r > 3 && HarborRankMenu.pageFor(r) != page) continue;
                int slot = HarborRankMenu.slot(r);
                assertTrue(cells.add(slot));
                assertTrue(slot >= 0 && slot < 36);
            }
            assertEquals(page == 9 ? 10 : 13, cells.size());
        }
    }

    @Test
    void badgesStopAtOneHundredAndRespectEmptyCells() {
        assertEquals("", HarborRankMenu.badges(0, 0));
        assertEquals("", HarborRankMenu.badges(0, 3));
        assertEquals(30, HarborRankMenu.badges(0, 13).length());
        String badges = HarborRankMenu.badges(9, 101);
        assertEquals(21, badges.length());
        assertEquals(0xe200 + 100 + 99, badges.charAt(19));
        assertEquals(0, HarborRankMenu.pageFor(101));
    }
}
