package wiki.creeper.harbor.quest.service;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Direction arrow picture drawn above the tracking action bar text (the {@code harbor:waypoint}
 * font of the resource pack). The action bar centers its whole line, so the arrow glyph is placed
 * with spaces that add up to zero width: it moves to the middle of the text, draws, and moves back
 * to where the text starts. The text width is measured with the vanilla default font advances.
 */
final class WaypointArrow {

    private static final Key FONT = Key.key("harbor", "waypoint");

    /** Every arrow glyph advances this much (a near-invisible marker pixel fixes its ink width). */
    private static final int GLYPH_ADVANCE = 17;

    /** Visual center of an arrow within its glyph (the frames are centered in 16-pixel cells). */
    private static final int GLYPH_CENTER = 8;

    /** Largest single space glyph (U+E209 = 512); bigger moves use several. */
    private static final int SPACE_BITS = 10;

    /**
     * Arrow frames in the texture, left to right: ↙ ← ↖ ↑ ↗ → ↘ ↓. Index = {@link
     * Tracker#direction} (↑ ↗ → ↘ ↓ ↙ ← ↖).
     */
    private static final int[] FRAME = {3, 4, 5, 6, 7, 0, 1, 2};

    /** ASCII advances of the vanilla default font (ascii.png), from '!' (0x21) to '~' (0x7E). */
    private static final byte[] ASCII = {
        2,
        4,
        6,
        6,
        6,
        6,
        2,
        4,
        4,
        4,
        6,
        2,
        6,
        2,
        6, // ! " # $ % & ' ( ) * + , - . /
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6, // 0-9
        2,
        2,
        5,
        6,
        5,
        6,
        7, // : ; < = > ? @
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        4,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        6, // A-Z
        4,
        6,
        4,
        6,
        6,
        3, // [ \ ] ^ _ `
        6,
        6,
        6,
        6,
        6,
        5,
        6,
        6,
        2,
        6,
        5,
        3,
        6,
        6,
        6,
        6,
        6,
        6,
        6,
        4,
        6,
        6,
        6,
        6,
        6,
        6, // a-z
        4,
        2,
        4,
        7 // { | } ~
    };

    private WaypointArrow() {}

    /**
     * The text with the arrow of the given direction (0-7, see {@link Tracker#direction}) above.
     */
    static Component above(Component text, int direction) {
        int lead = Math.round(width(text) / 2f) - GLYPH_CENTER;
        String glyphs =
                space(lead)
                        + (char) (0xE220 + FRAME[Math.floorMod(direction, 8)])
                        + space(-lead - GLYPH_ADVANCE);
        return Component.text()
                .append(
                        Component.text(glyphs, NamedTextColor.WHITE)
                                .font(FONT)
                                .shadowColor(ShadowColor.none()))
                .append(text)
                .build();
    }

    /** Spaces of the waypoint font that move the pen by {@code pixels} (±1023 at most). */
    static String space(int pixels) {
        int left = Math.min(Math.abs(pixels), (1 << SPACE_BITS) - 1);
        char base = pixels < 0 ? '\uE210' : '\uE200';
        StringBuilder sb = new StringBuilder();
        for (int bit = 0; bit < SPACE_BITS; bit++) {
            if ((left & (1 << bit)) != 0) {
                sb.append((char) (base + bit));
            }
        }
        return sb.toString();
    }

    /** Width in GUI pixels of a component drawn in the default font (bold adds 1 per glyph). */
    static int width(Component component) {
        return width(component, false);
    }

    private static int width(Component component, boolean parentBold) {
        TextDecoration.State state = component.decoration(TextDecoration.BOLD);
        boolean bold =
                state == TextDecoration.State.NOT_SET
                        ? parentBold
                        : state == TextDecoration.State.TRUE;
        int sum = 0;
        String content =
                component instanceof TextComponent t
                        ? t.content()
                        : component.children().isEmpty()
                                ? PlainTextComponentSerializer.plainText().serialize(component)
                                : "";
        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            i += Character.charCount(cp);
            sum += advance(cp) + (bold && cp != ' ' ? 1 : 0);
        }
        for (Component child : component.children()) {
            sum += width(child, bold);
        }
        return sum;
    }

    /** Advance of one character in the vanilla default font (unknown symbols count as 6). */
    static int advance(int cp) {
        if (cp == ' ') {
            return 4;
        }
        if (cp > ' ' && cp < 0x7F) {
            return ASCII[cp - 0x21];
        }
        if (cp >= 0xAC00 && cp <= 0xD7AF) {
            return 8; // Hangul syllables: unifont, size override left 1 right 15
        }
        if ((cp >= 0x1100 && cp <= 0x11FF)
                || (cp >= 0x3001 && cp <= 0x9FFF)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFF01 && cp <= 0xFF5E)) {
            return 9; // full-width unifont ranges (left 0 right 15)
        }
        return switch (cp) {
            case '·' -> 2;
            case '●' -> 5;
            case '…' -> 8;
            default -> 6; // ▲ ▼ and most other symbols of nonlatin_european
        };
    }
}
