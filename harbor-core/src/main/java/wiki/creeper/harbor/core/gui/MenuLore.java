package wiki.creeper.harbor.core.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import net.kyori.adventure.text.flattener.FlattenerListener;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Keeps menu tooltips narrow (proposed): a lore line wider than {@link #MAX_WIDTH} is split at
 * spaces into lines of about equal width, each piece keeping its colour. {@link Menu#button}
 * applies it to every button, so messages do not have to be broken by hand.
 */
public final class MenuLore {

    /** Widest lore line in GUI pixels (about 21 Hangul characters). Proposed value. */
    static final int MAX_WIDTH = 190;

    private MenuLore() {}

    private record Piece(String text, Style style) {}

    /** Prepare only the menu copy. Tool attributes still apply to the underlying item. */
    public static ItemStack wrap(ItemStack item) {
        if (item.isEmpty()) return item;

        ItemLore lore = item.getData(DataComponentTypes.LORE);
        var lines = lore == null ? List.<Component>of() : lore.lines();
        var out = lines.isEmpty() ? lines : tidy(lines);
        boolean wrapLore = !out.equals(lines);
        var display = item.getData(DataComponentTypes.TOOLTIP_DISPLAY);
        boolean hideAttributes = showsAttributes(item, display);
        // Profile metadata draws the portrait but also adds a technical line to the tooltip.
        boolean hideProfile =
                item.hasData(DataComponentTypes.PROFILE)
                        && (display == null
                                || (!display.hideTooltip()
                                        && !display.hiddenComponents()
                                                .contains(DataComponentTypes.PROFILE)));
        if (!wrapLore && !hideAttributes && !hideProfile) return item;

        var button = item.clone();
        if (wrapLore) button.setData(DataComponentTypes.LORE, ItemLore.lore(out));
        if (hideAttributes || hideProfile) {
            var builder = TooltipDisplay.tooltipDisplay();
            if (display != null) {
                builder.splitLines(display.splitLines())
                        .hiddenComponents(display.hiddenComponents());
            }
            if (hideAttributes) builder.addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (hideProfile) builder.addHiddenComponents(DataComponentTypes.PROFILE);
            button.setData(DataComponentTypes.TOOLTIP_DISPLAY, builder.build());
        }
        return button;
    }

    private static boolean showsAttributes(ItemStack item, @Nullable TooltipDisplay display) {
        if (display != null
                && (display.hideTooltip()
                        || display.hiddenComponents()
                                .contains(DataComponentTypes.ATTRIBUTE_MODIFIERS))) {
            return false;
        }
        var attributes = item.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        return attributes != null && !attributes.modifiers().isEmpty();
    }

    private static final net.kyori.adventure.text.format.TextColor LIGHT =
            net.kyori.adventure.text.format.TextColor.color(0xD3D3D3);

    private static Component readable(Component c) {
        if (!(c instanceof TextComponent) || c.font() != null) return c;
        var color = c.color();
        if (color != null
                && (color.value() == 0x555555
                        || color.value() == 0xAAAAAA
                        || color.value() == 0xC9D3E3)) c = c.color(LIGHT);
        if (!c.children().isEmpty())
            c = c.children(c.children().stream().map(MenuLore::readable).toList());
        return c;
    }

    public static List<Component> tidy(List<Component> input) {
        List<Component> out = new ArrayList<>();
        boolean space = false;
        for (Component raw : input) {
            if (!textOnly(raw)) {
                out.add(raw);
                space = false;
                continue;
            }
            for (var line :
                    lines(
                            readable(raw)
                                    .colorIfAbsent(LIGHT)
                                    .decorationIfAbsent(
                                            TextDecoration.ITALIC, TextDecoration.State.FALSE))) {
                var parts = pieces(line);
                if (parts.stream().allMatch(p -> p.text().isBlank())) {
                    space = !out.isEmpty();
                    continue;
                }
                if (space) out.add(Component.empty());
                space = false;
                if (parts.stream()
                        .anyMatch(
                                p ->
                                        p.style().font() != null
                                                && !wiki.creeper.harbor.core.api.ClickHints.FONT
                                                        .equals(p.style().font()))) out.add(line);
                else out.addAll(wrap(line));
            }
        }
        return out.size() > 256 ? input : out;
    }

    /**
     * Splits a message at its line breaks, each piece keeping the colour it had (cutting the
     * MiniMessage text instead would separate a colour tag from the text it colours).
     */
    static List<Component> lines(Component message) {
        if (!textOnly(message)) {
            return List.of(message);
        }
        List<Piece> pieces = pieces(message);
        if (pieces.stream().noneMatch(p -> p.text().indexOf('\n') >= 0)) {
            return List.of(message);
        }
        List<Component> out = new ArrayList<>();
        List<Piece> current = new ArrayList<>();
        for (Piece p : pieces) {
            String text = p.text();
            int start = 0;
            for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', start)) {
                if (i > start) {
                    current.add(new Piece(text.substring(start, i), p.style()));
                }
                out.add(build(current));
                current = new ArrayList<>();
                start = i + 1;
            }
            if (start < text.length()) {
                current.add(new Piece(text.substring(start), p.style()));
            }
        }
        out.add(build(current));
        return out;
    }

    /** One lore line as one or more lines no wider than {@link #MAX_WIDTH}. */
    static List<Component> wrap(Component line) {
        if (!textOnly(line)) {
            return List.of(line);
        }
        List<Piece> pieces = pieces(line);
        int total = 0;
        for (Piece p : pieces) {
            total += width(p.text());
        }
        if (total <= MAX_WIDTH) {
            return List.of(line);
        }
        // Even lines read better than one full line and a short tail
        int lines = (total + MAX_WIDTH - 1) / MAX_WIDTH;
        int limit = Math.min(MAX_WIDTH, total / lines + 24);
        List<Component> out = new ArrayList<>();
        List<Piece> current = new ArrayList<>();
        int used = 0;
        var words = words(pieces);
        for (int index = 0; index < words.size(); index++) {
            Piece word = words.get(index);
            int w = width(word.text());
            if (!word.text().isBlank() && (index == 0 || words.get(index - 1).text().isBlank())) {
                for (int k = index + 1; k < words.size() && !words.get(k).text().isBlank(); k++)
                    w += width(words.get(k).text());
            } else if (!word.text().isBlank()) w = 0;
            if (used > 0 && used + w > limit && !word.text().isBlank()) {
                out.add(build(current));
                current = new ArrayList<>();
                used = 0;
            }
            if (used == 0 && word.text().isBlank()) {
                continue; // no leading space on a new line
            }
            if (width(word.text()) + used <= MAX_WIDTH || word.text().isBlank()) {
                current.add(word);
                used += width(word.text());
                continue;
            }
            for (int offset = 0; offset < word.text().length(); ) {
                int next = word.text().offsetByCodePoints(offset, 1);
                String glyph = word.text().substring(offset, next);
                if (used + width(glyph) > MAX_WIDTH) {
                    out.add(build(current));
                    current = new ArrayList<>();
                    used = 0;
                }
                current.add(new Piece(glyph, word.style()));
                used += width(glyph);
                offset = next;
            }
        }
        if (!current.isEmpty()) {
            out.add(build(current));
        }
        return out.size() <= 1 ? List.of(line) : out;
    }

    /** Only plain text can be measured and cut; translations and keybinds are left alone. */
    private static boolean textOnly(Component c) {
        if (!(c instanceof TextComponent)) {
            return false;
        }
        for (Component child : c.children()) {
            if (!textOnly(child)) {
                return false;
            }
        }
        return true;
    }

    /** The line as runs of text, each with the style it ends up with. */
    private static List<Piece> pieces(Component line) {
        List<Piece> out = new ArrayList<>();
        Deque<Style> styles = new ArrayDeque<>();
        ComponentFlattener.basic()
                .flatten(
                        line,
                        new FlattenerListener() {
                            @Override
                            public void pushStyle(Style style) {
                                Style parent = styles.peek();
                                styles.push(parent == null ? style : parent.merge(style));
                            }

                            @Override
                            public void component(String text) {
                                if (!text.isEmpty()) {
                                    Style style = styles.peek();
                                    out.add(new Piece(text, style == null ? Style.empty() : style));
                                }
                            }

                            @Override
                            public void popStyle(Style style) {
                                styles.pop();
                            }
                        });
        return out;
    }

    /** Splits the runs into words and the spaces between them. */
    private static List<Piece> words(List<Piece> pieces) {
        List<Piece> out = new ArrayList<>();
        for (Piece p : pieces) {
            String text = p.text();
            int start = 0;
            for (int i = 1; i <= text.length(); i++) {
                if (i == text.length() || (text.charAt(i) == ' ') != (text.charAt(start) == ' ')) {
                    out.add(new Piece(text.substring(start, i), p.style()));
                    start = i;
                }
            }
        }
        return out;
    }

    private static Component build(List<Piece> pieces) {
        // Drop the space the line was cut at
        int end = pieces.size();
        while (end > 0 && pieces.get(end - 1).text().isBlank()) {
            end--;
        }
        TextComponent.Builder line =
                Component.text().decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        for (Piece p : pieces.subList(0, end)) {
            line.append(Component.text(p.text(), p.style()));
        }
        return line.build().colorIfAbsent(LIGHT);
    }

    /** Approximate width in GUI pixels: Hangul and other wide glyphs 9, a space 4, the rest 6. */
    static int width(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            width += c >= 0x1100 ? 9 : c == ' ' ? 4 : 6;
        }
        return width;
    }
}
