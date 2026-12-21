package wiki.creeper.harbor.mahjong;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.List;
import java.util.function.IntFunction;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

/** Transparent hit areas. Keep the geometry in sync with boutique.fsh. */
final class BoutiqueMouse {
    private static final Key FONT = Key.key("harbor", "boutique");

    // Persisted option 9 uses the pack's resolution estimate (0), not the
    // maximum possible GUI scale. Explicit choices remain independent of it.
    static int frameScale(int scale, boolean wide) {
        return (scale == 9 ? 0 : scale) + (wide ? 16 : 0);
    }

    static int sharedScale(String value) {
        return value.length() == 1 && value.charAt(0) >= '1' && value.charAt(0) <= '8'
                ? value.charAt(0) - '0'
                : 0;
    }

    static int action(int row, int col, boolean wide) {
        if (wide) {
            if (row >= 24) return 45 + col;
            if (row >= 10 && row < 22) return 9 + 9 * ((row - 10) / 3) + col;
            return 0;
        }
        if (row >= 16) return 45 + col;
        if (row >= 7 && row < 15) return 9 + 9 * ((row - 7) / 2) + col;
        return 0;
    }

    static int edge(int col, boolean floor) {
        return floor ? Math.round(306f * (62 + 164 * col) / 1600) : 34 * col;
    }

    // Alpha 1 survives font loading but is discarded by the text shader. A real
    // glyph gives even an otherwise empty line bounds for the style finder.
    private static Component gap(int width) {
        String glyph =
                switch (width) {
                    case 47 -> "\ue005";
                    case 51 -> "\ue006";
                    case 18 -> "\ue007";
                    case 31 -> "\ue000";
                    case 32 -> "\ue001";
                    case 34 -> "\ue002";
                    case 12 -> "\ue003";
                    case 153 -> "\ue004";
                    default ->
                            throw new IllegalArgumentException("Unsupported hit width: " + width);
                };
        return Component.text(glyph).font(FONT);
    }

    static Dialog dialog(boolean wide, IntFunction<Key> key) {
        var art = Component.text().shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        for (int row = 0; row < (wide ? 27 : 18); row++) {
            if (row != 0) art.appendNewline();
            if (action(row, 0, wide) == 0) {
                art.append(gap(153)).append(gap(153));
                if (wide) art.append(gap(153));
                continue;
            }
            boolean floor = row < (wide ? 22 : 15);
            if (floor) art.append(gap(wide ? 18 : 12));
            for (int col = 0; col < 9; col++) {
                int width = wide ? (floor ? 47 : 51) : edge(col + 1, floor) - edge(col, floor);
                art.append(
                        gap(width)
                                .clickEvent(ClickEvent.custom(key.apply(action(row, col, wide)))));
            }
            if (floor) art.append(gap(wide ? 18 : 12));
        }
        return surface(art.build(), wide ? 459 : 306, key.apply(90));
    }

    static Dialog surface(Component art, int width, Key back) {
        var base =
                DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(List.of(DialogBody.plainMessage(art, width + 8)))
                        .build();
        var exit =
                ActionButton.builder(Component.empty())
                        .width(1)
                        .action(DialogAction.customClick(back, null))
                        .build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.notice(exit)));
    }
}
