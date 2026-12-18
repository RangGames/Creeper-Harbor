package wiki.creeper.harbor.core.api;

import java.util.regex.Pattern;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * Mouse prompts in server-authored instructions. Keep player input and command arguments literal.
 */
public final class ClickHints {
    public static final Key FONT = Key.key("harbor:mouse");
    private static final Pattern CLICK = Pattern.compile("(좌·우|좌|우)클릭(하세요|하면|하고|한 뒤|해요|해서|해)?");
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
                                            .append(Component.text(ending(m.group(2)))))
                    .build();

    private ClickHints() {}

    private static String button(String side) {
        return switch (side) {
            case "좌" -> LEFT;
            case "우" -> RIGHT;
            default -> LEFT + RIGHT;
        };
    }

    private static String ending(String verb) {
        if (verb == null) return "";
        return switch (verb) {
            case "하세요" -> " 누르세요";
            case "하면" -> " 누르면";
            case "하고" -> " 누르고";
            case "한 뒤" -> " 누른 뒤";
            case "해요" -> " 눌러요";
            default -> " 눌러";
        };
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
                                        + ending(m.group(2)));
    }

    public static Component text(String raw, TextColor color) {
        return decorate(Component.text(raw, color));
    }

    public static Component decorate(Component line) {
        return line.replaceText(LEGACY);
    }
}
