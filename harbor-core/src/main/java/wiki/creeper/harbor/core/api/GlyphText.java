package wiki.creeper.harbor.core.api;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Helpers for placing resource pack glyphs (pictures in a font) next to text the client centers by
 * itself (action bar, button labels): the width of text in the server pack's default font (vanilla
 * ASCII, Hangul of the merged Mc둥근모 pack), and pen moves made of the space glyphs of the pack font
 * {@code harbor:waypoint} (U+E200~E209 move right by 1~512, U+E210~E219 move left by 1~512,
 * proposed).
 */
public final class GlyphText {

    /** Font holding the space glyphs. */
    public static final Key SPACE_FONT = Key.key("harbor", "waypoint");

    /** Largest single space glyph (U+E209 = 512); bigger moves use several. */
    private static final int SPACE_BITS = 10;

    /**
     * Advances of the vanilla default font (ascii.png) from '!' (0x21) to '~' (0x7E), one digit
     * each.
     */
    private static final String ASCII =
            "2466662444626266666666666225656766666666466666666666666666464663"
                    + "666665662653666666646666664247";

    private GlyphText() {}

    /**
     * Space glyphs (in {@link #SPACE_FONT}) that move the pen by {@code pixels} (±1023 at most).
     */
    public static String space(int pixels) {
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
    public static int width(Component component) {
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

    /**
     * Advance of one character in the server pack's default font (unknown symbols count as 6). The
     * merged Mc둥근모 pack replaces the default font: its space is 3 wide and its Hangul syllables are
     * bitmap glyphs, 8 or 9 wide by their ink.
     */
    public static int advance(int cp) {
        if (cp == ' ') {
            return 3;
        }
        if (cp > ' ' && cp < 0x7F) {
            return ASCII.charAt(cp - 0x21) - '0';
        }
        if (cp >= 0xAC00 && cp <= 0xD7A3) {
            return hangulAdvance(cp);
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

    /** Medial vowels whose syllables end one pixel earlier: ㅓ ㅕ ㅚ ㅝ ㅟ ㅢ ㅣ. */
    private static final int NARROW_VOWELS =
            1 << 4 | 1 << 6 | 1 << 11 | 1 << 14 | 1 << 16 | 1 << 19 | 1 << 20;

    /** Final consonants that fill the full width even after a narrow vowel: ㄳ ㄽ ㅄ ㅆ. */
    private static final int WIDE_FINALS = 1 << 3 | 1 << 12 | 1 << 18 | 1 << 20;

    /**
     * Advance of a Hangul syllable in Mc둥근모 (measured from its glyph sheets): 8 when the vowel has
     * its stem at the right edge and the final consonant does not reach past it, otherwise 9.
     */
    private static int hangulAdvance(int cp) {
        int index = cp - 0xAC00;
        int vowel = index / 28 % 21;
        int last = index % 28;
        boolean narrow = (NARROW_VOWELS >> vowel & 1) != 0 && (WIDE_FINALS >> last & 1) == 0;
        return narrow ? 8 : 9;
    }
}
