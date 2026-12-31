package wiki.creeper.harbor.core.api;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Helpers for placing resource pack glyphs (pictures in a font) next to text the client centers by
 * itself (action bar, button labels): the width of text in the server pack's default font, and pen
 * moves made of the space glyphs of the pack font {@code harbor:waypoint} (U+E200~E209 move right
 * by 1~512, U+E210~E219 move left by 1~512, U+E20F/U+E21F by half a pixel, proposed).
 *
 * <p>The default font is Pretendard (a TTF provider, 14 px at GUI scale 2), whose advances are
 * whole screen pixels at that scale: widths here are in GUI pixels, multiples of 0.5. Characters
 * the font lacks fall back to the older bitmap pages (unifont widths). Text in {@link #SMALL_FONT}
 * (Pretendard at 12 px) is measured with its own advances; any other font counts as the default.
 */
public final class GlyphText {

    /** Font holding the space glyphs. */
    public static final Key SPACE_FONT = Key.key("harbor", "waypoint");

    /** The pack's small text font (Pretendard at 12 px). */
    public static final Key SMALL_FONT = Key.key("harbor", "small");

    /** Largest single space glyph (U+E209 = 512); bigger moves use several. */
    private static final int SPACE_BITS = 10;

    /** Half-pixel space glyphs (right, left). */
    private static final char HALF_RIGHT = '';

    private static final char HALF_LEFT = '';

    /** Advances of the default font. */
    private static final Advances DEFAULT = new Advances("/font/pretendard-advances.txt", 12);

    /** Advances of {@link #SMALL_FONT}. */
    private static final Advances SMALL = new Advances("/font/pretendard-small-advances.txt", 10);

    private GlyphText() {}

    /**
     * Space glyphs (in {@link #SPACE_FONT}) that move the pen by {@code pixels} (±1023 at most).
     */
    public static String space(int pixels) {
        int left = Math.min(Math.abs(pixels), (1 << SPACE_BITS) - 1);
        char base = pixels < 0 ? '' : '';
        StringBuilder sb = new StringBuilder();
        for (int bit = 0; bit < SPACE_BITS; bit++) {
            if ((left & (1 << bit)) != 0) {
                sb.append((char) (base + bit));
            }
        }
        return sb.toString();
    }

    /**
     * Space glyphs that move the pen by {@code pixels}, rounded to the nearest half pixel (±1023 at
     * most).
     */
    public static String space(float pixels) {
        int halves = Math.round(pixels * 2);
        String whole = space(halves / 2);
        if (halves % 2 == 0) {
            return whole;
        }
        return whole + (halves < 0 ? HALF_LEFT : HALF_RIGHT);
    }

    /**
     * Width in GUI pixels (a multiple of 0.5) of a component drawn in the default font, or in
     * {@link #SMALL_FONT} where a component sets it (bold adds 1 per glyph).
     */
    public static float width(Component component) {
        return width(component, false, DEFAULT) / 2f;
    }

    /** Width in half pixels. */
    private static int width(Component component, boolean parentBold, Advances parentFont) {
        Key fontKey = component.font();
        Advances font = fontKey == null ? parentFont : SMALL_FONT.equals(fontKey) ? SMALL : DEFAULT;
        TextDecoration.State state = component.decoration(TextDecoration.BOLD);
        boolean bold =
                state == TextDecoration.State.NOT_SET
                        ? parentBold
                        : state == TextDecoration.State.TRUE;
        boolean mouse = ClickHints.FONT.equals(fontKey);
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
            if ((cp == 0xe110 || cp == 0xe111) && QualityStars.UI_FONT.equals(fontKey)) {
                sum += 18;
                continue;
            }
            sum += mouse ? (cp == 0xeba0 ? 16 : 14) : font.halves(cp) + (bold && cp != ' ' ? 2 : 0);
        }
        for (Component child : component.children()) {
            sum += width(child, bold, font);
        }
        return sum;
    }

    /** Advance of one character in the server pack's default font, in GUI pixels. */
    public static float advance(int cp) {
        return DEFAULT.halves(cp) / 2f;
    }

    /** Advance (whole pixels) of a character Pretendard lacks, in the older bitmap pages. */
    private static int fallback(int cp) {
        if ((cp >= 0x1100 && cp <= 0x11FF)
                || (cp >= 0x3001 && cp <= 0x9FFF)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFF01 && cp <= 0xFF5E)) {
            return 9; // full-width unifont ranges (left 0 right 15)
        }
        return 6; // most other symbols of nonlatin_european
    }

    /**
     * Advances of one Pretendard size, read from a table generated from the pack's TTF: lines of a
     * first codepoint in hex and the advances (half pixels) of the run starting there.
     */
    private static final class Advances {

        /** Advances by codepoint (BMP), -1 where the font has no glyph. */
        private final byte[] table;

        /** Advance of every Hangul syllable (left out of the table). */
        private final int hangul;

        Advances(String resource, int hangul) {
            this.table = load(resource);
            this.hangul = hangul;
        }

        int halves(int cp) {
            if (cp >= 0xAC00 && cp <= 0xD7A3) {
                return hangul;
            }
            if (cp < table.length && table[cp] >= 0) {
                return table[cp];
            }
            return fallback(cp) * 2;
        }

        private static byte[] load(String resource) {
            byte[] table = new byte[0x10000];
            Arrays.fill(table, (byte) -1);
            try (InputStream in = GlyphText.class.getResourceAsStream(resource)) {
                if (in == null) {
                    throw new IllegalStateException(resource + " missing");
                }
                BufferedReader reader =
                        new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) {
                        continue;
                    }
                    String[] parts = line.trim().split(" ", -1);
                    int cp = Integer.parseInt(parts[0], 16);
                    for (int i = 1; i < parts.length; i++, cp++) {
                        table[cp] = (byte) Integer.parseInt(parts[i]);
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return table;
        }
    }
}
