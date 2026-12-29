package wiki.creeper.harbor.social.hud;

import java.util.ArrayList;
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
        return amount(balance, 0, unit);
    }

    static Component amount(long balance, int cents, Component unit) {
        String value = wiki.creeper.harbor.common.ledger.Gold.format(balance, cents);
        Component label = Component.text(value + " ", NamedTextColor.WHITE).append(unit);
        if (GlyphText.width(label) > 52) label = label.font(GlyphText.SMALL_FONT);
        if (GlyphText.width(label) > 52 && cents > 0)
            label =
                    Component.text(value.replace(",", "") + " ", NamedTextColor.WHITE)
                            .append(unit)
                            .font(GlyphText.SMALL_FONT);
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
        // Title element 3 uses only code 15. Codes 16..387 carry short journal strips
        // so the shader can reserve the height of one or two cards instead of all three.
        int group = Math.clamp(rows - 2, 0, 2);
        int element = size == 3 ? 15 : 3;
        int base = size == 3 ? 132 * group : 16 + 124 * group + (size == 2 ? 42 : 0);
        List<List<Component>> labels = new ArrayList<>();
        for (int i = 0; i < size; i++) labels.add(goalLines(cards.get(i), i == 2 ? 4 : 2));
        int height = heightPixels(size, labels.getLast().size());
        // Repeat the separator strip at artwork rows 81 and 153. The final tile has transparent
        // padding below its rounded edge, in two-pixel steps from 5 through 23.
        int strips = height / 24;
        for (int i = 0; i < strips; i++) {
            int tile =
                    switch (i) {
                        case 0 -> 0;
                        case 3, 6 -> 5;
                        default -> 1;
                    };
            line.sprite(element, base + 12 * i, BACKGROUND_X, (char) (0xe348 + tile), 104);
        }
        line.sprite(
                element,
                base + 12 * strips,
                BACKGROUND_X,
                (char) (0xe356 + (height % 24 - 5) / 2),
                104);
        for (int i = 0; i < size; i++) {
            Card card = cards.get(i);
            int top = base + titleY(i);
            line.sprite(element, top, 7, card.main() ? '' : '', card.main() ? 11 : 4);
            float x = card.main() ? 20 : 12;
            line.label(
                    element,
                    top,
                    x,
                    fit(card.name(), 96 - x, false)
                            .color(card.main() ? TextColor.color(0xffb62d) : NamedTextColor.WHITE));
            int y = base + firstGoalY(i);
            for (Component label : labels.get(i)) {
                line.label(element, y, 6.5f, label);
                y += GOAL_PITCH;
            }
        }
    }

    // The second half of each 256px lane marks the background for hbStatus.
    private static final int BACKGROUND_X = 128;

    private static final int GOAL_PITCH = 8;

    private static int titleY(int slot) {
        return slot == 0 ? 6 : 9 + 36 * slot;
    }

    private static int firstGoalY(int slot) {
        return titleY(slot) + 12;
    }

    /** Artwork is twice GUI scale. Match the 13 pixels above the first marker. */
    static int heightPixels(int cards, int lines) {
        int slot = cards - 1;
        int end = lines == 0 ? titleY(slot) + 7 : firstGoalY(slot) + GOAL_PITCH * lines;
        return 2 * end + 13;
    }

    static List<Component> goalLines(Card card, int limit) {
        List<Component> labels = new ArrayList<>();
        List<Goal> goals = card.goals();
        if (goals.size() > limit)
            goals = goals.stream().sorted(Comparator.comparing(Goal::done)).limit(limit).toList();

        int remaining = limit;
        for (Goal goal : goals) {
            Component count =
                    Component.text(" " + goal.value() + "/" + goal.total())
                            .color(TextColor.color(0xafff00));
            String text = goal.text().strip();
            float available = 89 - GlyphText.width(count);
            if (remaining > goals.size() && GlyphText.width(Component.text(text)) > available) {
                int cut =
                        prefix(
                                text,
                                Math.min(85, GlyphText.width(Component.text(text)) - 10),
                                false);
                if (cut > 0 && cut < text.length()) {
                    labels.add(style(Component.text(text.substring(0, cut)), goal.done()));
                    text = text.substring(cut).stripLeading();
                    remaining--;
                }
            }
            labels.add(style(fit(text, available, true), goal.done()).append(count));
        }
        return labels;
    }

    private static Component style(Component text, boolean done) {
        return done
                ? text.color(TextColor.color(0xaaaaaa)).decorate(TextDecoration.STRIKETHROUGH)
                : text.color(NamedTextColor.WHITE);
    }

    private static Component label(String s, boolean small) {
        Component text = Component.text(s);
        return small ? text.font(GlyphText.SMALL_FONT) : text;
    }

    private static int prefix(String s, float width, boolean small) {
        int end = 0;
        while (end < s.length()) {
            int next = s.offsetByCodePoints(end, 1);
            if (GlyphText.width(label(s.substring(0, next), small)) > width) break;
            end = next;
        }
        return end;
    }

    static Component fit(String s, float width, boolean goal) {
        Component text = Component.text(s);
        if (GlyphText.width(text) <= width) return text;
        boolean small = !goal;
        if (small && GlyphText.width(label(s, true)) <= width) return label(s, true);
        int cut = prefix(s, width - GlyphText.width(label("…", small)), small);
        return label(s.substring(0, cut).stripTrailing() + "…", small);
    }
}
