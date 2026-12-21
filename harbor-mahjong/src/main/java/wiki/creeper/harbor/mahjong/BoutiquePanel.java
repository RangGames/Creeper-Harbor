package wiki.creeper.harbor.mahjong;

import io.papermc.paper.dialog.Dialog;
import java.util.*;
import java.util.function.IntFunction;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * One layout for both the shader and the client's text hit tests. Coordinates are GUI pixels and
 * 9px rows.
 */
final class BoutiquePanel {
    static final int PLAIN = 0, BUTTON = 1, ACCENT = 2, DANGER = 3, MUTED = 4, PAPER = 5;
    private static final Key FONT = Key.key("harbor", "boutique_menu");

    // Shift one-line labels down by five GUI pixels within an 18px cell.
    private static final Key CENTERED = Key.key("harbor", "boutique_centered");

    record Cell(
            int x,
            int row,
            int width,
            int rows,
            int style,
            int icon,
            int action,
            String label,
            String tip) {}

    // Plot artwork is in the map atlas. The wire encodes icon + 1 as unsigned 254.
    static final int PLOT = -2;

    final List<Cell> cells = new ArrayList<>();
    final int width, lines, top, back;
    final boolean home;

    BoutiquePanel(boolean wide, int rows, int back, boolean home) {
        this.home = home;
        width = wide ? 459 : 306;
        lines = wide ? 25 : 18;
        top = lines - rows;
        this.back = back;
    }

    void add(
            int x, int y, int w, int h, int style, int icon, int action, String label, String tip) {
        cells.add(new Cell(x, top + y, w, h, style, icon, action, label, tip));
    }

    void row(int y, int h, int col, int count, int style, int code, String text) {
        int x = col * width / count;
        add(x, y, (col + 1) * width / count - x, h, style, -1, code, text, "");
    }

    void title(int y, String text) {
        row(y, 1, 0, 1, PLAIN, 0, text);
    }

    void encode(byte[] data) {
        data[19] = (byte) (home ? 0 : cells.size());
        data[20] = (byte) lines;
        data[21] = (byte) top;
        data[23] = (byte) (cells.stream().anyMatch(c -> c.icon == PLOT) ? 1 : 0);
        if (home) return;
        int i = 24;
        for (Cell c : cells) {
            data[i++] = (byte) c.x;
            data[i++] = (byte) c.width;
            data[i++] = (byte) (c.row + 32 * (c.x >> 8));
            data[i++] = (byte) (c.rows + 32 * (c.width >> 8));
            data[i++] = (byte) c.style;
            data[i++] = (byte) (c.icon + 1);
        }
    }

    // Each bitmap has a low-alpha pixel at the final column to fix its advance.
    static int advance(int c) {
        return c == ' ' ? 3 : c < 128 ? 4 : 7;
    }

    private static String fill(int n) {
        StringBuilder out = new StringBuilder();
        while (n > 0) {
            int run = Math.min(n, 64);
            if (n > 1 && n - run == 1) run--;
            if (run == 1) out.append('\ue100');
            else out.append((char) (0xe100 + run - 1));
            n -= run;
        }
        return out.toString();
    }

    static Component hit(int width) {
        return Component.text(fill(width)).font(FONT);
    }

    static String fit(String text, int width) {
        int used = 0;
        for (int i = 0; i < text.length(); i++) {
            used += advance(text.charAt(i));
            if (used > width - 2) return text.substring(0, Math.max(0, i - 1)) + ".";
        }
        return text;
    }

    private static Component content(Cell c, int line) {
        String[] words = c.label.split("\\n", -1);
        int start =
                c.icon == PLOT
                        ? c.rows - 1
                        : c.icon >= 0 ? c.rows - words.length - 1 : (c.rows - words.length) / 2;
        String str = line >= start && line < start + words.length ? words[line - start] : "";
        int rgb =
                switch (c.style) {
                    case BUTTON, PAPER -> 0x542919;
                    case MUTED -> 0x63483b;
                    case DANGER -> 0x832417;
                    default -> 0xffefd0;
                };
        // Full-width rows with player names use the client's own Unicode font.
        if (str.startsWith("@")) return Component.text(str.substring(1), TextColor.color(rgb));
        str = fit(str, c.width);
        int gap = c.width - str.chars().map(BoutiquePanel::advance).sum();
        return Component.text(fill(gap / 2) + str + fill(gap - gap / 2), TextColor.color(rgb))
                .font(c.rows == 2 && words.length == 1 ? CENTERED : FONT);
    }

    Dialog dialog(IntFunction<Key> key) {
        var art = Component.text().shadowColor(ShadowColor.none());
        cells.sort(Comparator.comparingInt(Cell::x));
        for (int i = 0; i < lines; i++) {
            if (i > 0) art.appendNewline();
            int x = 0;
            for (Cell c : cells) {
                if (i < c.row || i >= c.row + c.rows) continue;
                if (c.x > x) art.append(Component.text(fill(c.x - x)).font(FONT));
                Component part = content(c, i - c.row);
                if (c.action != 0) part = part.clickEvent(ClickEvent.custom(key.apply(c.action)));
                if (!c.tip.isEmpty()) part = part.hoverEvent(Component.text(c.tip));
                art.append(part);
                x = c.x + c.width;
            }
            if (x < width) art.append(Component.text(fill(width - x)).font(FONT));
        }
        return BoutiqueMouse.surface(art.build(), width, key.apply(back));
    }
}
