package wiki.creeper.harbor.core.fx;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxHud;

/** Latest immutable glyph per bus slot, bounded to a single viewer's page. */
final class FxGlyphs {
    static final Key FONT = Key.key("harbor", "fx");
    static final String GLYPH = "\uE000";
    private final @Nullable Component[] glyphs = new @Nullable Component[FxShared.SLOTS];
    private final int[] previous = new int[FxShared.SLOTS];

    private boolean hasBackground;

    private Component glyph(int slot, int value) {
        Component c = glyphs[slot];
        if (c == null || previous[slot] != value) {
            c = Component.text(GLYPH, TextColor.color(FxShared.glyph(slot, value)));
            previous[slot] = value;
            glyphs[slot] = c;
        }
        return c;
    }

    // During a boss fight the camera and gauges change every tick. Static values can
    // travel on the existing effect display instead. The two displays have the same
    // opacity and each glyph carries its own address. No extra entities or pack changes.
    private static boolean combat(FxPage page) {
        return (page.get(FxHud.slot(FxShared.H_WIDGETS)) & FxShared.W_BOSS) != 0;
    }

    private static boolean foreground(int slot) {
        return slot == FxShared.MAGIC
                || slot == FxShared.SEQ
                || slot == FxShared.FLAGS
                || (slot >= FxShared.EYE_X && slot <= FxShared.EYE_Z)
                || (slot >= FxHud.slot(FxShared.H_WIDGETS)
                        && slot <= FxHud.slot(FxShared.H_FISH_DANGER))
                || slot == FxHud.slot(FxHud.H_BOSS_TIME);
    }

    boolean backgroundChanged(FxPage page) {
        if (combat(page) != hasBackground) return true;
        if (!hasBackground) return false;
        for (int slot : FxPage.GLOBAL_SLOTS) {
            if (!foreground(slot) && previous[slot] != page.get(slot)) return true;
        }
        return false;
    }

    Component globals(FxPage page) {
        var b = Component.text().font(FONT);
        boolean split = combat(page);
        for (int slot : FxPage.GLOBAL_SLOTS) {
            if (!split || foreground(slot)) b.append(glyph(slot, page.get(slot)));
        }
        return b.build();
    }

    Component effects(FxPage page) {
        var b = Component.text().font(FONT);
        hasBackground = combat(page);
        if (hasBackground) {
            for (int slot : FxPage.GLOBAL_SLOTS) {
                if (!foreground(slot)) b.append(glyph(slot, page.get(slot)));
            }
        }
        appendEffects(b, page.effects());
        return b.build();
    }

    private void appendEffects(TextComponent.Builder b, int[] table) {
        // Slot addresses travel in the red channel. Empty rows still send kind=0
        // to clear old effects, but no shader reads their remaining nine slots.
        for (int i = 0; i < table.length; i += FxShared.FX_STRIDE) {
            int count = (table[i + FxShared.FX_KIND] & 255) == 0 ? 1 : FxShared.FX_STRIDE;
            for (int k = 0; k < count; k++) b.append(glyph(FxShared.FX_BASE + i + k, table[i + k]));
        }
    }
}
