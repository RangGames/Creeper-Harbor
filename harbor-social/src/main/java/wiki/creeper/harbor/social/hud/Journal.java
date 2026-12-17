package wiki.creeper.harbor.social.hud;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import wiki.creeper.harbor.core.api.GlyphText;

/** Wallet and journal coordinates are in GUI pixels at half the source artwork size. */
final class Journal {
    record Goal(String text, int value, int total) {
        boolean done() {
            return value >= total;
        }
    }

    record Card(String name, boolean main, List<Goal> goals) {}

    private Journal() {}

    static Component amount(long balance, Component unit) {
        String value = String.format(Locale.ROOT, "%,d", balance);
        Component label = Component.text(value + " ", NamedTextColor.WHITE).append(unit);
        if (GlyphText.width(label) > 52) label = label.font(GlyphText.SMALL_FONT);
        if (GlyphText.width(label) > 52) {
            value = String.format(Locale.ROOT, "%.3g", (double) balance);
            label =
                    Component.text(value + " ", NamedTextColor.WHITE)
                            .append(unit)
                            .font(GlyphText.SMALL_FONT);
        }
        return label;
    }

    static void wallet(StatusLine line, Component gold, Component pearl) {
        line.sprite(14, 0, 0, '', 72);
        line.sprite(14, 13, 0, '', 72);
        line.label(14, 1, 68 - GlyphText.width(gold), gold);
        line.label(14, 14, 68 - GlyphText.width(pearl), pearl);
    }

    static void draw(StatusLine line, List<Card> cards, int rows) {
        int size = Math.min(cards.size(), 3);
        if (size == 0) return;
        int base = 120 * Math.clamp(rows - 2, 0, 2);
        // Strip height 12 keeps every vertex within one 19px boss bar line.
        int strips =
                switch (size) {
                    case 1 -> 2;
                    case 2 -> 5;
                    default -> 10;
                };
        for (int i = 0; i < strips; i++)
            line.sprite(15, base + 12 * i, 0, (char) (0xe348 + i), 104);
        if (size < 3) line.sprite(15, base + 12 * strips, 0, size == 1 ? '' : '', 104);
        for (int i = 0; i < size; i++) {
            Card card = cards.get(i);
            int top =
                    base
                            + switch (i) {
                                case 0 -> 5;
                                case 1 -> 40;
                                default -> 70;
                            };
            line.sprite(15, top, 7, card.main() ? '' : '', card.main() ? 11 : 4);
            float x = card.main() ? 20 : 12;
            line.label(
                    15,
                    top,
                    x,
                    fit(card.name(), 96 - x, false)
                            .color(card.main() ? TextColor.color(0xffb62d) : NamedTextColor.WHITE));
            int limit = i == 2 ? 4 : 2;
            List<Goal> goals = card.goals();
            if (goals.size() > limit)
                goals =
                        goals.stream()
                                .sorted(Comparator.comparing(Goal::done))
                                .limit(limit)
                                .toList();
            int y = top + (i == 1 ? 10 : 11);
            int remaining = limit;
            for (Goal goal : goals) {
                Component count =
                        small(" " + goal.value() + "/" + goal.total())
                                .color(TextColor.color(0xafff00));
                String text = goal.text().strip();
                float available = 89 - GlyphText.width(count);
                if (remaining > goals.size() && GlyphText.width(small(text)) > available) {
                    int cut = prefix(text, Math.min(85, GlyphText.width(small(text)) - 10));
                    if (cut > 0 && cut < text.length()) {
                        line.label(15, y, 6.5f, style(small(text.substring(0, cut)), goal.done()));
                        text = text.substring(cut).stripLeading();
                        y += 7;
                        remaining--;
                    }
                }
                line.label(
                        15, y, 6.5f, style(fit(text, available, true), goal.done()).append(count));
                y += 7;
            }
        }
    }

    private static Component style(Component text, boolean done) {
        return done
                ? text.color(TextColor.color(0xaaaaaa)).decorate(TextDecoration.STRIKETHROUGH)
                : text.color(NamedTextColor.WHITE);
    }

    private static Component small(String s) {
        return Component.text(s).font(GlyphText.SMALL_FONT);
    }

    private static int prefix(String s, float width) {
        int end = 0;
        while (end < s.length()) {
            int next = s.offsetByCodePoints(end, 1);
            if (GlyphText.width(small(s.substring(0, next))) > width) break;
            end = next;
        }
        return end;
    }

    static Component fit(String s, float width, boolean small) {
        if (!small && GlyphText.width(Component.text(s)) <= width) return Component.text(s);
        if (GlyphText.width(small(s)) <= width) return small(s);
        return small(
                s.substring(0, prefix(s, width - GlyphText.width(small("…")))).stripTrailing()
                        + "…");
    }
}
