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

    static int action(int row, int col) {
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

    static Dialog dialog(IntFunction<Key> key) {
        var art = Component.text().shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        for (int row = 0; row < 18; row++) {
            if (row != 0) art.appendNewline();
            if (action(row, 0) == 0) {
                art.append(gap(153)).append(gap(153));
                continue;
            }
            boolean floor = row < 15;
            if (floor) art.append(gap(edge(0, true)));
            for (int col = 0; col < 9; col++) {
                int width = edge(col + 1, floor) - edge(col, floor);
                art.append(gap(width).clickEvent(ClickEvent.custom(key.apply(action(row, col)))));
            }
            if (floor) art.append(gap(306 - edge(9, true)));
        }
        var base =
                DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(List.of(DialogBody.plainMessage(art.build(), 314)))
                        .build();
        var exit =
                ActionButton.builder(Component.empty())
                        .width(1)
                        .action(DialogAction.customClick(key.apply(90), null))
                        .build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.notice(exit)));
    }
}
