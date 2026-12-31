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
        assertTrue(render(rows).contains("고등어 ×2 · 최대 32.5cm"));
        assertTrue(render(rows).contains("".repeat(3)));
        assertFalse(rows.advance(41));
        assertTrue(rows.advance(101));
        assertFalse(render(rows).contains("미끼"));
        assertTrue(rows.advance(139));
        assertTrue(rows.advance(140));
        assertEquals("", render(rows));
    }

    @Test
    void limitsRowsAndDeclinesUnsafeText() {
        ActivityRows rows = new ActivityRows();
        for (int i = 0; i < 6; i++) assertTrue(rows.add(new Entry("획득", "물건" + i, 1, 0, 0), i));
        assertFalse(rows.add(new Entry("획득", "가\n나", 1, 0, 0), 5));
        assertFalse(rows.add(new Entry("획득", "\ue349", 1, 0, 0), 5));
        assertFalse(render(rows).contains("물건0"));
        assertTrue(render(rows).contains("물건1"));
    }

    @Test
    void combinesActualPaymentsAndReplacesProgress() {
        ActivityRows rows = new ActivityRows();
        assertTrue(rows.add(new Entry("구매", "지렁이", 2, 0, 0, -2, 0), 0));
        assertTrue(rows.add(new Entry("판매", "지렁이", 1, 0, 0, 10, 0), 1));
        assertTrue(rows.add(new Entry("구매", "지렁이", 3, 0, 0, -4, 0), 2));
        assertTrue(rows.add(new Entry("진행", "첫 캐스팅", 1, 0, 0, 0, 3), 3));
        assertTrue(rows.add(new Entry("진행", "첫 캐스팅", 2, 0, 0, 0, 3), 4));
        String text = render(rows);
        assertTrue(text.contains("지렁이 ×5"));
        assertTrue(text.contains("-6G"));
        assertTrue(text.contains("+10G"));
        assertFalse(text.contains("1/3"));
        assertTrue(text.contains("2/3"));
    }

    @Test
    void onlyItemsWithFlatSpritesUseIcons() {
        ActivityRows rows = new ActivityRows();
        for (String name : new String[] {"감자", "설탕", "양파"}) {
            Entry e = Entry.amount("구매", name, 1);
            assertTrue(rows.add(e, 0));
            assertTrue(
                    render(rows)
                            .contains(
                                    String.valueOf(
                                            java.util.Objects.requireNonNull(
                                                            ActivityIcon.forItem(e))
                                                    .glyph())));
        }
        assertNull(ActivityIcon.forItem(Entry.amount("판매", "항구 고등어", 1)));
        assertNull(ActivityIcon.forItem(Entry.amount("진행", "양파", 1)));
        assertTrue(rows.add(Entry.amount("거래", "거래 처리 중이에요. 잠시만 기다려 주세요.", 0), 1));
        assertTrue(rows.add(Entry.amount("잠금", "일괄 판매·경매·제작·납품·기부·방류 제외", 0), 2));
        assertTrue(rows.add(new Entry("낚시", "항구 고등어", 2, 32.5, 3), 3));
    }
}
