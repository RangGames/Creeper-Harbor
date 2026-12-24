package wiki.creeper.harbor.core.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.ItemModels;

/** Coordinates in the approved 176px canvas. Cursor always returns to the title origin. */
class PanelCanvas {
    static final String LABEL = "harbor:ui/inventory_label";
    static final int INK = 0x4d301e, PAPER = 0xfff3ce, TEAL = 0x134c52, BROWN = 0x844425;
    private static final Key FONT = Key.key("harbor", "inventory");

    private record Glyph(char code, int advance) {}

    private static final Map<String, Glyph> ART = load();
    private static final int[] LINES = {
        9, 31, 34, 40, 46, 49, 56, 61, 66, 70, 75, 78, 80, 85, 90, 94, 99, 103, 112, 121
    };

    private static Map<String, Glyph> load() {
        Map<String, Glyph> map = new HashMap<>();
        try (var in =
                Objects.requireNonNull(
                        PanelCanvas.class.getResourceAsStream("/harbor-inventory.txt"))) {
            new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .forEach(
                            line -> {
                                String[] a = line.split(" ", -1);
                                map.put(
                                        a[0] + ":" + a[1],
                                        new Glyph(
                                                (char) Integer.parseInt(a[2]),
                                                Integer.parseInt(a[3])));
                            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(map);
    }

    static Component frame() {
        var g = Objects.requireNonNull(ART.get("frame6:0"));
        return move(-8).append(Component.text(String.valueOf(g.code())).font(FONT))
                .append(move(8 - g.advance()));
    }

    static boolean available() {
        return ItemModels.available(Harbor.api().content().snapshot(), LABEL);
    }

    final InventoryPage page;
    final int size, bottom;
    final String title;
    final @Nullable Menu menu;
    private final ItemStack[] icons;
    private final boolean[] placed;
    private final TextComponent.Builder art =
            Component.text().color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
    private final TextComponent.Builder words = Component.text();

    PanelCanvas(InventoryPage page, Inventory inventory, Component original) {
        this(
                page,
                inventory.getHolder(false) instanceof Menu m ? m : null,
                inventory.getContents(),
                original);
    }

    PanelCanvas(
            InventoryPage page, @Nullable Menu owner, ItemStack[] contents, Component original) {
        this.page = page;
        this.menu = owner;
        size = contents.length;
        bottom = size - 9;
        icons = contents;
        placed = new boolean[size];
        title = plain(original);
        sprite("frame" + (size / 9), 0, 0);
    }

    static String plain(Component c) {
        return PlainTextComponentSerializer.plainText()
                .serialize(c)
                .replaceAll("[\\p{Co}\\p{Cntrl}§]", "")
                .strip();
    }

    static int x(int s) {
        return 16 + s % 9 * 18;
    }

    static int y(int s) {
        return 31 + s / 9 * 18;
    }

    private static Component move(float x) {
        return Component.text(GlyphText.space(x)).font(GlyphText.SPACE_FONT);
    }

    void sprite(String name, int x, int y) {
        Glyph g = Objects.requireNonNull(ART.get(name + ":" + y), name + " at " + y);
        art.append(move(x - 8))
                .append(Component.text(String.valueOf(g.code())).font(FONT))
                .append(move(8 - x - g.advance()));
    }

    void tile(String style, int x, int y, int w, int h) {
        sprite(style + w + "_" + h, x, y);
    }

    private static float width(String s) {
        return GlyphText.width(Component.text(s));
    }

    void text(int x, int y, int max, String value, int color) {
        drawText(x, y, max, value, color, false, false);
    }

    // Keep the seven-pixel face. Only tighten complete Hangul syllables, never combining marks.
    private static boolean canTighten(String s, int max) {
        return s.length() > 1
                && width(s) - (s.length() - 1) * 0.5f <= max
                && s.chars().allMatch(cp -> cp >= 0xAC00 && cp <= 0xD7A3);
    }

    private void drawText(
            int x, int y, int max, String value, int color, boolean left, boolean caption) {
        if (value.isBlank()) return;
        int line = LINES[0];
        for (int v : LINES) if (Math.abs(y - v) < Math.abs(y - line)) line = v;
        String s = value.strip();
        float w = width(s);
        boolean tight = false;
        if (caption && w > max) {
            String compact = s.replace(" ", "");
            float compactWidth = width(compact);
            tight = compactWidth > max && canTighten(compact, max);
            if (compactWidth <= max || tight) {
                s = compact;
                w = compactWidth - (tight ? (s.length() - 1) * 0.5f : 0);
            }
        }
        if (w > max) {
            int end = s.length();
            while (end > 0 && width(s.substring(0, end) + "…") > max)
                end = s.offsetByCodePoints(end, -1);
            s = s.substring(0, end) + "…";
            w = width(s);
        }
        float dx = left ? x - 8 : Math.round(2 * (x - 8) - w) / 2f;
        var font = Key.key("harbor", "inventory/text_" + line);
        var ink = TextColor.color(color);
        words.append(move(dx));
        if (tight) {
            for (int i = 0; i < s.length(); i++) {
                if (i > 0) words.append(move(-0.5f));
                words.append(Component.text(s.substring(i, i + 1), ink).font(font));
            }
        } else {
            words.append(Component.text(s, ink).font(font));
        }
        words.append(move(-dx - w));
    }

    void note(int cy, String text) {
        text(88, cy, 154, text, BROWN);
    }

    boolean has(int s) {
        if (s < 0 || s >= size) return false;
        var item = icons[s];
        return item != null
                && !item.isEmpty()
                && !Key.key(UiIcons.BLANK).equals(item.getData(DataComponentTypes.ITEM_MODEL));
    }

    Material type(int s) {
        return has(s) ? icons[s].getType() : Material.AIR;
    }

    boolean selected(int s) {
        return menu != null && menu.selected(s);
    }

    String name(int s) {
        return has(s) ? plain(icons[s].effectiveName()) : "";
    }

    String lore(int s, int line) {
        if (!has(s)) return "";
        var l = icons[s].getData(DataComponentTypes.LORE);
        return l != null && line < l.lines().size() ? plain(l.lines().get(line)) : "";
    }

    String label(String key) {
        return plain(Harbor.api().messages().get("inventory_ui." + key));
    }

    String value(int index, String fallback) {
        var m = menu;
        return m == null ? fallback : m.panelValue(index, fallback);
    }

    int count(int from, int to) {
        int n = 0;
        for (int i = from; i <= to; i++) if (has(i)) n++;
        return n;
    }

    void cover(int s, int left, int top, int w, int h) {
        if (!has(s)) return;
        placed[s] = true;
        var m = menu;
        if (m != null) m.cover(s, left, top, w, h);
    }

    void keep(int s) {
        placed[s] = true;
    }

    void hide(int s) {
        cover(s, x(s) - 8, y(s) - 8, 16, 16);
    }

    void band(int row, String t) {
        tile("d", 8, 23 + row * 18, 160, 16);
        text(88, 31 + row * 18, 154, t, PAPER);
    }

    void guide(String t) {
        band(0, t);
        hide(4);
    }

    void btn(int s, int w, String style, String caption) {
        if (!has(s)) return;
        int l = x(s) - w / 2, top = y(s) - 8;
        tile(style, l, top, w, 16);
        boolean light = style.equals("card") || style.equals("sm");
        drawText(x(s), y(s), w - (light ? 6 : 4), caption, light ? INK : PAPER, false, true);
        cover(s, l, top, w, 16);
    }

    void button(int s, String caption) {
        btn(s, 32, selected(s) ? "a" : "b", caption);
    }

    void badge(int s, int top, int w, String icon, String label, boolean selected) {
        if (!has(s)) return;
        tile(selected ? "a" : "card", x(s) - w / 2, top, w, 35);
        sprite(icon, x(s) - 8, top + 4);
        drawText(x(s), top + 26, w - 6, label, selected ? PAPER : INK, false, true);
        cover(s, x(s) - w / 2, top, w, 35);
    }

    void hero(String icon, String name, String description) {
        tile("card", 8, 23, 160, 34);
        tile("d", 12, 26, page == InventoryPage.AIRSHIP ? 28 : 26, 26);
        sprite(icon, page == InventoryPage.AIRSHIP ? 18 : 17, 31);
        drawText(44, 34, 116, name, INK, true, false);
        drawText(44, 46, 116, description, BROWN, true, false);
        hide(13);
    }

    void box(int s, String style, int w) {
        if (has(s)) {
            tile(style, x(s) - w / 2, y(s) - 8, w, 16);
            placed[s] = true;
        }
    }

    void grid(int from, int to) {
        for (int i = from; i <= to && i < size; i++) if (!placed[i]) cell(i);
    }

    void cell(int s) {
        sprite("slot", x(s) - 8, y(s) - 8);
        placed[s] = true;
    }

    void arrows() {
        box(bottom, "b", 16);
        box(bottom + 8, "b", 16);
    }

    void footer(String s) {
        arrows();
        bandCenter(bottom + 4, s);
    }

    void bandCenter(int slot, String s) {
        if (has(slot)) {
            btn(slot, 92, "d", s);
            return;
        }
        tile("d", x(slot) - 46, y(slot) - 8, 92, 16);
        text(x(slot), y(slot), 87, s, PAPER);
    }

    Component finish(String caption) {
        text(88, 9, 161, caption, PAPER);
        if (page != InventoryPage.SELL)
            for (int s = 0; s < size; s++) if (!placed[s] && has(s)) cell(s);
        return art.append(words.build()).build();
    }
}
