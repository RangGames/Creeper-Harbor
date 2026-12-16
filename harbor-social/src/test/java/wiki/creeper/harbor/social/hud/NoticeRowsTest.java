package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class NoticeRowsTest {
    @Test
    void staticFramesSkipRenderingButFadesAndRemovalRedraw() {
        NoticeRows rows = new NoticeRows();
        for (int tick = 0; tick < 1200; tick++) {
            assertFalse(rows.advance(tick, 40));
        }
        rows.add(Component.text("A"), 6);
        for (int i = 0; i <= 49; i++) {
            boolean changed = rows.advance(1200 + i, 40);
            assertEquals(i <= 8 || (i >= 40 && i <= 47), changed, "tick " + i);
        }
    }

    @Test
    void fourthNoticeReplacesOldestAndSlidesOtherRows() {
        NoticeRows rows = new NoticeRows();
        for (String name : new String[] {"A", "B", "C"}) {
            rows.add(Component.text(name), 6);
        }
        for (int tick = 0; tick < 10; tick++) {
            rows.advance(tick, 200);
        }
        rows.add(Component.text("D"), 6);
        for (int tick = 10; tick <= 25; tick++) {
            assertTrue(rows.advance(tick, 200));
        }
        assertFalse(rows.advance(26, 200));
        StatusLine actual = new StatusLine();
        rows.draw(actual);
        StatusLine expected = new StatusLine();
        for (int i = 0; i < 3; i++) {
            expected.row(i, StatusLine.OPAQUE, 0, Component.text("BCD".substring(i, i + 1)), 6);
        }
        assertEquals(expected.build(), actual.build());
    }
}
