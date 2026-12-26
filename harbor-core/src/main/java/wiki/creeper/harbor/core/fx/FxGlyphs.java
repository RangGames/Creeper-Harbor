package wiki.creeper.harbor.core.fx;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;

/** Latest immutable glyph per bus slot, bounded to a single viewer's page. */
final class FxGlyphs {
    static final Key FONT = Key.key("harbor", "fx");
    static final String GLYPH = "\uE000";
    private final @Nullable Component[] glyphs = new @Nullable Component[FxShared.SLOTS];
    private final int[] previous = new int[FxShared.SLOTS];

    private Component glyph(int slot, int value) {
        Component c = glyphs[slot];
        if (c == null || previous[slot] != value) {
            c = Component.text(GLYPH, TextColor.color(FxShared.glyph(slot, value)));
            previous[slot] = value;
            glyphs[slot] = c;
        }
        return c;
    }

    Component globals(FxPage page) {
        var b = Component.text().font(FONT);
        for (int slot : FxPage.GLOBAL_SLOTS) b.append(glyph(slot, page.get(slot)));
        return b.build();
    }

    Component effects(int[] table) {
        var b = Component.text().font(FONT);
        // Slot addresses travel in the red channel. Empty rows still send kind=0
        // to clear old effects, but no shader reads their remaining nine slots.
        for (int i = 0; i < table.length; i += FxShared.FX_STRIDE) {
            int count = (table[i + FxShared.FX_KIND] & 255) == 0 ? 1 : FxShared.FX_STRIDE;
            for (int k = 0; k < count; k++) b.append(glyph(FxShared.FX_BASE + i + k, table[i + k]));
        }
        return b.build();
    }
}
