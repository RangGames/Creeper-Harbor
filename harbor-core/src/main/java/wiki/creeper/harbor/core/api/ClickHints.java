package wiki.creeper.harbor.core.api;

import java.util.regex.Pattern;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * Mouse prompts in server-authored instructions. Keep player input and command arguments literal.
 */
public final class ClickHints {
    public static final Key FONT = Key.key("harbor:mouse");
    private static final Pattern CLICK =
            Pattern.compile("(좌·우|좌|우)클릭([ \t]+(?:[하해][가-힣]*|한 뒤|할 때|할 수)|[가-힣]*)");
    private static final String LEFT = "\ueba0";
    private static final String RIGHT = "\ueba1";
    private static final TextReplacementConfig LEGACY =
            TextReplacementConfig.builder()
                    .match(CLICK)
                    .replacement(
                            (m, b) ->
                                    Component.empty()
                                            .append(
                                                    Component.text(
                                                                    button(m.group(1)),
                                                                    NamedTextColor.WHITE)
                                                            .font(FONT)
                                                            .decoration(
                                                                    TextDecoration.ITALIC, false)
                                                            .decoration(TextDecoration.BOLD, false))
                                            .append(
                                                    Component.text(
                                                            caption(m.group(0), m.group(2)))))
                    .build();

    private ClickHints() {}

    private static String button(String side) {
        return switch (side) {
            case "좌" -> LEFT;
            case "우" -> RIGHT;
            default -> LEFT + RIGHT;
        };
    }

    // Compact controls (Shift+우클릭, 좌클릭 · ...) use the image alone. In a sentence
    // keep the author's verb, particles and register next to the button.
    private static String caption(String word, String suffix) {
        return suffix.isEmpty() ? "" : " " + word;
    }

    /** Run before MiniMessage expands player-provided placeholders. */
    public static String template(String raw) {
        if (!raw.contains("클릭")) return raw;
        return CLICK.matcher(raw)
                .replaceAll(
                        m ->
                                "<font:harbor:mouse><white><!italic><!bold>"
                                        + button(m.group(1))
                                        + "</!bold></!italic></white></font>"
                                        + caption(m.group(0), m.group(2)));
    }

    public static Component text(String raw, TextColor color) {
        return decorate(Component.text(raw, color));
    }

    public static Component decorate(Component line) {
        for (Component part : line.iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (FONT.equals(part.font())) return line;
        }
        return line.replaceText(LEGACY);
    }
}
