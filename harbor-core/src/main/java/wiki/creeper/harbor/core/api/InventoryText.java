package wiki.creeper.harbor.core.api;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;

/** A layer of inventory labels measured in the pack's 8x oversampled fonts. */
public final class InventoryText {
    public static final int TITLE_WIDTH = 161;
    private static final short[][] ADVANCES = load();
    private final TextComponent.Builder labels = Component.text();
    // Waypoint moves are in half pixels. Carry the remaining eighths into the next move
    // so errors never accumulate across cards or columns.
    private float pen;

    public enum Face {
        REGULAR("text", 0),
        COMPACT("compact", 1),
        NAME("name", 2),
        SHORT("short", 3),
        NARROW("narrow", 4);

        private final String prefix;

        private final int column;

        Face(String prefix, int column) {
            this.column = column;
            this.prefix = prefix;
        }

        public float advance(int cp) {
            if (cp == 0xe110 || cp == 0xe111) return 9;
            int code = cp >= 0xac00 && cp <= 0xd7a3 ? 0xac00 : cp;
            int value = code < 65536 ? ADVANCES[column][code] : -1;
            return value >= 0 ? value / 8f : GlyphText.advance(cp);
        }

        public float width(String text) {
            float width = 0;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i);
                width += advance(cp);
                i += Character.charCount(cp);
            }
            return width;
        }

        private Key font(int line) {
            return Key.key("harbor", "inventory/" + prefix + "_" + line);
        }
    }

    private static short[][] load() {
        var table = new short[Face.values().length][65536];
        for (var row : table) Arrays.fill(row, (short) -1);
        try (var input =
                        Objects.requireNonNull(
                                InventoryText.class.getResourceAsStream(
                                        "/font/inventory-advances.txt"));
                var reader =
                        new BufferedReader(
                                new InputStreamReader(input, StandardCharsets.US_ASCII))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("#") || line.isBlank()) continue;
                var fields = line.split(" ", -1);
                int cp = Integer.parseInt(fields[0], 16);
                for (int i = 0; i < table.length; i++)
                    table[i][cp] = Short.parseShort(fields[i + 1]);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return table;
    }

    /** Used on player-name baselines. All 16-character account names fit the 52 px OX card. */
    public static Face nameFace(String name, int max) {
        for (var face : new Face[] {Face.COMPACT, Face.NAME, Face.SHORT}) {
            if (face.width(name) <= max) return face;
        }
        return Face.NARROW;
    }

    public static String fit(Face face, String text, int max) {
        if (face.width(text) <= max) return text;
        float used = face.width("…");
        if (used > max) return "";
        int end = 0;
        while (end < text.length()) {
            int cp = text.codePointAt(end);
            used += face.advance(cp);
            if (used > max) break;
            end += Character.charCount(cp);
        }
        return text.substring(0, end).stripTrailing() + "…";
    }

    private void moveTo(float x) {
        float dx = Math.round((x - pen) * 2) / 2f;
        labels.append(Component.text(GlyphText.space(dx)).font(GlyphText.SPACE_FONT));
        pen += dx;
    }

    public void draw(int x, int y, String text, int color, Face face, boolean left, boolean tight) {
        if (text.isEmpty()) return;
        var font = face.font(y);
        var ink = TextColor.color(color);
        float width = face.width(text) - (tight ? (text.length() - 1) * 0.5f : 0);
        moveTo(x - 8 - (left ? 0 : width / 2));
        if (tight) {
            // Only complete Hangul syllables are eligible for manual tracking.
            for (int i = 0; i < text.length(); i++) {
                if (i > 0)
                    labels.append(
                            Component.text(GlyphText.space(-0.5f)).font(GlyphText.SPACE_FONT));
                labels.append(Component.text(text.substring(i, i + 1), ink).font(font));
            }
        } else if (y == 103 && (text.indexOf(0xe110) >= 0 || text.indexOf(0xe111) >= 0)) {
            // The fish record caption uses its own shifted font, including the bitmap stars.
            labels.append(
                    Component.text(text, ink)
                            .font(font)
                            .replaceText(
                                    b ->
                                            b.match("[]+")
                                                    .replacement(
                                                            (m, t) ->
                                                                    Component.text(
                                                                            m.group(),
                                                                            TextColor.color(
                                                                                    0xffffff)))));
        } else labels.append(Component.text(text, ink).font(font));
        pen += width;
        moveTo(0);
    }

    public Component build() {
        return labels.build();
    }
}
