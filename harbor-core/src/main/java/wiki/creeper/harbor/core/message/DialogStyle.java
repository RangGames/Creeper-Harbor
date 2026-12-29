package wiki.creeper.harbor.core.message;

import io.papermc.paper.registry.data.dialog.body.DialogBody;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.TextColor;
import org.jspecify.annotations.Nullable;

/** The pack's normal and highlighted button faces are both light parchment (#DCB98A). */
@SuppressWarnings("UnstableApiUsage")
final class DialogStyle {
    private DialogStyle() {}

    private static final TextColor INK = TextColor.color(0x402A1D);

    static Component button(Component label) {
        return paint(label, INK, true);
    }

    static Component message(Component line) {
        return paint(line, TextColor.color(0xF7F4ED), false);
    }

    private static Component paint(Component part, TextColor inherited, boolean button) {
        // Preserve bitmap glyphs, e.g. fleet flags and swatches, including the actual chosen RGB.
        TextColor color =
                part.font() == null
                        ? ink(part.color(), inherited, button)
                        : part.color() == null ? TextColor.color(0xffffff) : part.color();
        Component result = part.color(color);
        if (part.children().isEmpty()) return result;
        return result.children(
                part.children().stream()
                        .map(child -> paint(child, part.font() == null ? color : inherited, button))
                        .toList());
    }

    private static TextColor ink(
            @Nullable TextColor original, TextColor inherited, boolean button) {
        if (original == null) return inherited;
        if (!button) {
            return switch (original.value()) {
                case 0x555555, 0xAAAAAA -> TextColor.color(0xD9E2ED);
                case 0x5555FF, 0x0000AA -> TextColor.color(0x9ECFFF);
                case 0xFF5555, 0xAA0000 -> TextColor.color(0xFF9999);
                default -> original;
            };
        }
        return switch (original.value()) {
            case 0x55FF55, 0x00AA00 -> TextColor.color(0x0A4536);
            case 0x55FFFF, 0x00AAAA, 0x5555FF, 0x0000AA -> TextColor.color(0x103955);
            case 0xFF8585, 0xFF5555, 0xAA0000 -> TextColor.color(0x761C1C);
            case 0xFFAA00, 0xFFFF55 -> TextColor.color(0x653108);
            case 0xFF55FF, 0xAA00AA -> TextColor.color(0x522359);
            default -> INK;
        };
    }

    static List<DialogBody> body(List<Component> lines) {
        if (lines.isEmpty()) return List.of();
        // Separate message widgets add 18 pixels between rows, hiding actions below long rosters.
        return List.of(
                DialogBody.plainMessage(
                        Component.join(
                                JoinConfiguration.newlines(),
                                lines.stream().map(DialogStyle::message).toList()),
                        290));
    }
}
