package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.ActivityFeed.Entry;

class ActivityRowsTest {
    private String render(ActivityRows rows) {
        StatusLine line = new StatusLine();
        rows.draw(line);
        return PlainTextComponentSerializer.plainText().serialize(line.build());
    }

    @Test
    void mergesWithoutRefreshingUnrelatedRows() {
        ActivityRows rows = new ActivityRows();
        assertTrue(rows.add(new Entry("낚시", "고등어", 1, 32.5, 2), 0));
        assertTrue(rows.add(new Entry("획득", "미끼", 2, 0, 0), 1));
        assertTrue(rows.add(new Entry("낚시", "고등어", 1, 21, 3), 40));
        assertTrue(rows.advance(40));
        assertTrue(render(rows).contains("고등어 ×2 · 최대 32.5cm ★★★"));
        assertFalse(rows.advance(41));
        assertTrue(rows.advance(141));
        assertFalse(render(rows).contains("미끼"));
        assertTrue(rows.advance(179));
        assertTrue(rows.advance(180));
        assertEquals("", render(rows));
    }

    @Test
    void limitsRowsAndDeclinesUnsafeText() {
        ActivityRows rows = new ActivityRows();
        for (int i = 0; i < 4; i++) assertTrue(rows.add(new Entry("획득", "물건" + i, 1, 0, 0), i));
        assertFalse(rows.add(new Entry("획득", "가\n나", 1, 0, 0), 5));
        assertFalse(rows.add(new Entry("획득", "\ue349", 1, 0, 0), 5));
        assertFalse(render(rows).contains("물건0"));
        assertTrue(render(rows).contains("물건1"));
    }
}
