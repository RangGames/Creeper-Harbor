package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;

class FxGlyphsTest {
    private static int color(Component c) {
        return Objects.requireNonNull(c.color()).value();
    }

    @Test
    void rowsKeepAddressesAndExplicitlyClearOnExpiry() {
        var glyphs = new FxGlyphs();
        var p = new FxPage();
        p.anchor(10, 60, 10);
        var empty = glyphs.effects(p.effects()).children();
        assertEquals(FxShared.FX_MAX, empty.size());
        for (int i = 0; i < empty.size(); i++)
            assertEquals(FxShared.glyph(FxShared.fx(i), 0), color(empty.get(i)));
        for (int i = 0; i < 2; i++) p.effect(1, i, 12, 60, 10, 1, 2, 0, 5 + i, 0xffffff, 100);
        p.expire(105);
        var values = p.effects();
        var sparse = glyphs.effects(values).children();
        assertEquals(FxShared.FX_MAX + FxShared.FX_STRIDE - 1, sparse.size());
        for (int i = 0; i < FxShared.FX_STRIDE; i++)
            assertEquals(
                    FxShared.glyph(FxShared.fx(1) + i, values[FxShared.FX_STRIDE + i]),
                    color(sparse.get(i + 1)));
        assertEquals(FxShared.glyph(FxShared.fx(2), 0), color(sparse.get(1 + FxShared.FX_STRIDE)));
        p.expire(106);
        assertEquals(empty, glyphs.effects(p.effects()).children());
    }

    @Test
    void globalsStayIdenticalAfterUpdates() {
        var p = new FxPage();
        var glyphs = new FxGlyphs();
        var before = glyphs.globals(p).children();
        p.anchor(-1, 22, 3);
        p.header(2, 20, 1, 22, 3);
        var after = glyphs.globals(p).children();
        assertSame(before.get(0), after.get(0));
        assertEquals(FxPage.GLOBAL_SLOTS.length, after.size());
        for (int i = 0; i < after.size(); i++) {
            int slot = FxPage.GLOBAL_SLOTS[i];
            assertEquals(FxShared.glyph(slot, p.get(slot)), color(after.get(i)));
        }
        assertEquals(FxShared.glyph(1, 0), color(before.get(1)));
    }
}
