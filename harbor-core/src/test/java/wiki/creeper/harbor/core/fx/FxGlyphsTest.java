package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxHud;

class FxGlyphsTest {
    private static int color(Component c) {
        return Objects.requireNonNull(c.color()).value();
    }

    @Test
    void rowsKeepAddressesAndExplicitlyClearOnExpiry() {
        var glyphs = new FxGlyphs();
        var p = new FxPage();
        p.anchor(10, 60, 10);
        var empty = glyphs.effects(p).children();
        assertEquals(FxShared.FX_MAX, empty.size());
        for (int i = 0; i < empty.size(); i++)
            assertEquals(FxShared.glyph(FxShared.fx(i), 0), color(empty.get(i)));
        for (int i = 0; i < 2; i++) p.effect(1, i, 12, 60, 10, 1, 2, 0, 5 + i, 0xffffff, 100);
        p.expire(105);
        var values = p.effects();
        var sparse = glyphs.effects(p).children();
        assertEquals(FxShared.FX_MAX + FxShared.FX_STRIDE - 1, sparse.size());
        for (int i = 0; i < FxShared.FX_STRIDE; i++)
            assertEquals(
                    FxShared.glyph(FxShared.fx(1) + i, values[FxShared.FX_STRIDE + i]),
                    color(sparse.get(i + 1)));
        assertEquals(FxShared.glyph(FxShared.fx(2), 0), color(sparse.get(1 + FxShared.FX_STRIDE)));
        p.expire(106);
        assertEquals(empty, glyphs.effects(p).children());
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

    @Test
    void combatUsesBothDisplaysWithoutLosingOrDuplicatingAnySlot() {
        var p = new FxPage();
        p.anchor(0, 66, 0);
        var glyphs = new FxGlyphs();
        var effects = glyphs.effects(p);
        assertFalse(glyphs.backgroundChanged(p));
        for (int step = 0; step < 260; step++) {
            boolean combat = step < 240;
            p.set(FxHud.slot(FxShared.H_WIDGETS), combat ? FxShared.W_BOSS : 0);
            p.set(FxHud.slot(FxShared.H_BOSS_HP), 500 - step);
            if (step == 80) p.set(FxShared.SEA_BASE, 32);
            if (step == 120) p.set(FxShared.SEA_BASE, 0);
            if (step == 160) p.anchor(3000, 66, 0);
            p.header(3, 62, step * .05, 66, 3);
            boolean refresh = glyphs.backgroundChanged(p);
            assertEquals(
                    step == 0 || step == 80 || step == 120 || step == 160 || step == 240, refresh);
            var header = glyphs.globals(p);
            if (refresh) effects = glyphs.effects(p);
            if (combat) assertTrue(header.children().size() < 30);
            else assertEquals(FxPage.GLOBAL_SLOTS.length, header.children().size());
            assertFalse(glyphs.backgroundChanged(p));
            var all = new HashMap<Integer, Integer>();
            for (var text : List.of(header, effects)) {
                for (var glyph : text.children()) {
                    int color = color(glyph);
                    assertNull(all.put(color >>> 16, color));
                }
            }
            assertEquals(FxPage.GLOBAL_SLOTS.length + FxShared.FX_MAX, all.size());
            for (int slot : FxPage.GLOBAL_SLOTS)
                assertEquals(FxShared.glyph(slot, p.get(slot)), all.get(slot));
            for (int row = 0; row < FxShared.FX_MAX; row++) {
                int slot = FxShared.fx(row);
                assertEquals(FxShared.glyph(slot, 0), all.get(slot));
            }
        }
    }
}
