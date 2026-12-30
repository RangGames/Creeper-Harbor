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
import wiki.creeper.harbor.core.api.DialogHeader;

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
            if (row >= 10 && row < 22) return 9 + 9 * ((row - 10) / 3) + col;
            return 0;
        }
        if (row >= 7 && row < 15) return 9 + 9 * ((row - 7) / 2) + col;
        return 0;
    }

    static int edge(int col) {
        return Math.round(306f * (62 + 164 * col) / 1600);
    }

    static int[] toolbar(BakeryGame.Phase phase) {
        return switch (phase) {
            case OPEN, COUNT -> new int[] {45, 50, 51, 89};
            case FIT -> new int[] {63, 46, 47, 89};
            default -> new int[] {45, 46, 47, 52};
        };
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

    static Dialog dialog(boolean wide, BakeryGame.Phase phase, IntFunction<Key> key) {
        var art = Component.text().shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        int[] commands = toolbar(phase);
        for (int row = 0; row < (wide ? 27 : 18); row++) {
            if (row != 0) art.appendNewline();
            if (row >= (wide ? 24 : 16)) {
                int width = wide ? 459 : 306;
                for (int j = 0; j < 4; j++)
                    art.append(
                            BoutiquePanel.hit((j + 1) * width / 4 - j * width / 4)
                                    .clickEvent(ClickEvent.custom(key.apply(commands[j]))));
                continue;
            }
            if (action(row, 0, wide) == 0) {
                art.append(gap(153)).append(gap(153));
                if (wide) art.append(gap(153));
                continue;
            }
            art.append(gap(wide ? 18 : 12));
            for (int col = 0; col < 9; col++) {
                int width = wide ? 47 : edge(col + 1) - edge(col);
                art.append(
                        gap(width)
                                .clickEvent(ClickEvent.custom(key.apply(action(row, col, wide)))));
            }
            art.append(gap(wide ? 18 : 12));
        }
        return surface(art.build(), wide ? 459 : 306, key.apply(90));
    }

    static Dialog surface(Component art, int width, Key back) {
        var base =
                DialogHeader.builder(Component.empty())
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
