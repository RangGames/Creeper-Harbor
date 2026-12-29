package wiki.creeper.harbor.social.play;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.social.SocialPage;

class CompanionMenusTest {
    @Test
    void choicesUseStructuredProgressAndExpireAtMidnight() {
        var done = new BondStore.Goal(1, 10, 10, true);
        var active = new BondStore.Goal(2, 0, 1, true);
        var ready = new BondStore.Goal(3, 1, 1, false);
        var waiting = new BondStore.Goal(4, 0, 1, false);
        assertEquals("done", done.state());
        assertEquals("active", active.state());
        assertEquals("ready", ready.state());
        assertEquals("waiting", waiting.state());
        var quests = new BondStore.Quests(200, List.of(done, ready, waiting));
        assertEquals(1, quests.selected());
        assertFalse(quests.available(done, 200));
        assertTrue(quests.available(ready, 200));
        assertTrue(quests.available(waiting, 200));
        assertFalse(quests.available(ready, 201));
        var full = new BondStore.Quests(200, List.of(done, active, ready, waiting));
        assertFalse(full.available(ready, 200));
        assertFalse(full.available(waiting, 200));
    }

    @Test
    void changingEligibilityClampsPagesWithoutSkippingOrDuplicatingChoices() {
        assertEquals(new SocialPage(0, 1, 0, 0), SocialPage.of(0, 3));
        assertEquals(new SocialPage(1, 3, 6, 12), SocialPage.of(13, 1, 6));
        assertEquals(new SocialPage(2, 3, 12, 13), SocialPage.of(13, 5, 6));
        assertThrows(IllegalArgumentException.class, () -> SocialPage.of(3, 0, 0));
        assertEquals(new SocialPage(0, 1, 0, 8), SocialPage.of(8, 1));
        assertEquals(new SocialPage(0, 2, 0, 8), SocialPage.of(9, -1));
        assertEquals(new SocialPage(1, 2, 8, 9), SocialPage.of(9, 10));
        for (int size = 1; size < 100; size++) {
            int start = 0;
            int pages = SocialPage.of(size, 0).pages();
            for (int n = 0; n < pages; n++) {
                var page = SocialPage.of(size, n);
                assertEquals(start, page.first());
                assertTrue(page.end() > start);
                assertTrue(page.end() - start <= 8);
                start = page.end();
            }
            assertEquals(size, start);
        }
    }
}
