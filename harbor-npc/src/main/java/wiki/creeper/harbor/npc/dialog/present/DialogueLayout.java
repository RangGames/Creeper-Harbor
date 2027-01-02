package wiki.creeper.harbor.npc.dialog.present;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.GlyphText;

/** Action bar coordinates are GUI pixels. Every layer returns the pen to the center. */
final class DialogueLayout {
    private static final Key ART = Key.key("harbor:speech/art");
    private static final TextColor GRADIENT = TextColor.color(0xfdfbfa);
    private static final TextColor WHITE = TextColor.color(0xffffff);
    private static final TextColor AQUA = TextColor.color(0x7ff5fc);
    private static final TextColor GOLD = TextColor.color(0xffdf91);
    static final int VISIBLE = 6;
    private static final int CHOICE_WIDTH = 94;
    private static final TextColor DIM = TextColor.color(0x848a94);
    private static final float MAX = 262;
    private static final TextColor COMMAND = TextColor.color(0x75D8FF);
    private static final java.util.regex.Pattern TOKEN =
            java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}_/:])/([\\p{L}][\\p{L}\\p{N}_-]*)");
    private final java.util.Map<String, List<Span>> commands = new java.util.HashMap<>();
    private boolean closeOnly;

    private record Span(int start, int end) {}

    // Resolve once per page, before typewriter animation can split the command or its suffix.
    void prepare(boolean dismiss, java.util.function.Predicate<String> registered) {
        closeOnly = dismiss;
        for (String line : new java.util.LinkedHashSet<>(lines)) {
            var matcher = TOKEN.matcher(line);
            while (matcher.find()) {
                String word = matcher.group(1);
                for (int end = word.length(); end > 0; end = word.offsetByCodePoints(end, -1)) {
                    String name = word.substring(0, end);
                    if (registered.test(name.toLowerCase(java.util.Locale.ROOT))) {
                        commands.computeIfAbsent(line, k -> new ArrayList<>())
                                .add(new Span(matcher.start(), matcher.start(1) + end));
                        break;
                    }
                }
            }
        }
    }

    boolean dismissOnly() {
        return closeOnly && last();
    }

    Component visibleText(String full, int split, Key font) {
        var spans = commands.get(full);
        if (spans == null) return Component.text(full.substring(0, split), WHITE).font(font);
        var out = Component.text();
        int cursor = 0;
        for (var span : spans) {
            if (span.start() >= split) break;
            if (cursor < span.start())
                out.append(Component.text(full.substring(cursor, span.start()), WHITE).font(font));
            cursor = Math.min(span.end(), split);
            out.append(Component.text(full.substring(span.start(), cursor), COMMAND).font(font));
        }
        if (cursor < split)
            out.append(Component.text(full.substring(cursor, split), WHITE).font(font));
        return out.build();
    }

    private final List<String> lines;
    private final List<String> labels;
    private final List<List<String>> tips;
    private int tipPart;
    private final String name;
    private final String title;
    private final String menuTitle;
    private final String confirm;
    private final String next;
    private final boolean nextOnly;
    private final String select;
    private final String close;
    private final boolean higherVoice;
    private boolean upper;
    private int sounded;
    private int revealed = 1;
    private int page;
    private int selected;
    private boolean priorPage;
    private String previous = "";

    DialogueLayout(
            String title,
            String menuTitle,
            Component speaker,
            @Nullable Component body,
            List<Dialogs.Choice> choices,
            String next,
            String select,
            String close,
            String confirm,
            boolean nextOnly,
            boolean higherVoice) {
        this.higherVoice = higherVoice;
        this.nextOnly = nextOnly;
        this.confirm = confirm;
        this.name = plain(speaker);
        this.title = supported(title);
        this.menuTitle = supported(menuTitle);
        this.next = next;
        this.select = select;
        this.close = close;
        lines = wrap(plain(body), MAX);
        labels = choices.stream().map(c -> plain(c.label()).replace('\n', ' ')).toList();
        tips = choices.stream().map(DialogueLayout::choiceNotes).toList();
    }

    // The side panel is narrow. Keep a full copy of long answers on the wider caption row.
    private static List<String> choiceNotes(Dialogs.Choice choice) {
        String label = plain(choice.label()).replace('\n', ' ');
        String note = plain(choice.tooltip()).replace('\n', ' ');
        if (width(label, 8) > CHOICE_WIDTH) {
            if (note.isBlank() || label.equals(note)) return wrap(label, MAX);
            String both = label + " · " + note;
            if (width(both, 8) <= MAX) return List.of(both);
            var parts = new ArrayList<>(wrap(label, MAX));
            parts.addAll(wrap(note, MAX));
            return List.copyOf(parts);
        }
        return wrap(note, MAX);
    }

    String note() {
        if (!last() || tips.isEmpty() || tips.get(selected).isEmpty()) return "";
        return tips.get(selected).get(tipPart);
    }

    boolean nextNote() {
        if (!last() || typing() || tips.isEmpty() || tips.get(selected).size() < 2) return false;
        tipPart = (tipPart + 1) % tips.get(selected).size();
        return true;
    }

    static String plain(@Nullable Component c) {
        return c == null
                ? ""
                : supported(PlainTextComponentSerializer.plainText().serialize(c).strip());
    }

    private static String supported(String text) {
        return text.replace('✔', '✓').replace('▸', '▶').replace('─', '—').replace('✦', '★');
    }

    static float width(String text, int size) {
        int sum = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            sum += DialogueMetrics.eighths(cp, size);
        }
        return sum / 8f;
    }

    static List<String> wrap(String text, float limit) {
        List<String> result = new ArrayList<>();
        for (String paragraph : text.split("\\R", -1)) {
            String rest = paragraph.strip();
            while (!rest.isEmpty()) {
                int end = 0, space = -1;
                float used = 0;
                while (end < rest.length()) {
                    int cp = rest.codePointAt(end);
                    used += width(Character.toString(cp), 8);
                    if (used > limit && end > 0) break;
                    if (cp == ' ') space = end;
                    end += Character.charCount(cp);
                }
                if (end < rest.length() && space > 0) end = space;
                result.add(rest.substring(0, end).strip());
                rest = rest.substring(end).stripLeading();
            }
        }
        return result;
    }

    private static String fit(String s, int size, float max) {
        if (width(s, size) <= max) return s;
        int end = 0;
        float used = width("…", size);
        while (end < s.length()) {
            int cp = s.codePointAt(end);
            used += width(Character.toString(cp), size);
            if (used > max) break;
            end += Character.charCount(cp);
        }
        return s.substring(0, end) + "…";
    }

    int pages() {
        return Math.max(1, (lines.size() + 1) / 2);
    }

    void sequence(int index, String previous) {
        priorPage = index > 0;
        this.previous = previous;
    }

    boolean backward() {
        if (page == 0) return false;
        page--;
        revealed = pageLength();
        sounded = revealed;
        tipPart = 0;
        return true;
    }

    boolean last() {
        return page + 1 >= pages();
    }

    int index() {
        return selected;
    }

    boolean numbered() {
        return last() && !nextOnly && !closeOnly && !labels.isEmpty();
    }

    private int menuStart() {
        return Math.max(0, Math.min(selected - 2, labels.size() - VISIBLE));
    }

    // Numbers belong to visible rows, not the underlying (possibly much longer) list.
    int choiceAt(int slot) {
        if (!numbered() || slot < 0 || slot >= Math.min(VISIBLE, labels.size())) return -1;
        return menuStart() + slot;
    }

    boolean forward() {
        if (last()) return false;
        page++;
        revealed = 1;
        sounded = 0;
        return true;
    }

    private int pageLength() {
        int count = 0;
        for (int i = page * 2; i < Math.min(page * 2 + 2, lines.size()); i++) {
            String line = lines.get(i);
            count += line.codePointCount(0, line.length());
        }
        return count;
    }

    boolean typing() {
        return revealed < pageLength();
    }

    boolean revealNext() {
        if (!typing()) return false;
        revealed++;
        return true;
    }

    boolean completeText() {
        if (!typing()) return false;
        revealed = pageLength();
        sounded = revealed;
        return true;
    }

    // Consume a cue once, even when the same page is resent for scrolling or HUD refresh.
    float takePitch() {
        if (sounded == revealed) return 0;
        sounded = revealed;
        int index = revealed - 1;
        for (int i = page * 2; i < Math.min(page * 2 + 2, lines.size()); i++) {
            String line = lines.get(i);
            int count = line.codePointCount(0, line.length());
            if (index < count) {
                int cp = line.codePointAt(line.offsetByCodePoints(0, index));
                if (!Character.isLetterOrDigit(cp)) return 0;
                float pitch =
                        (upper ? 1.15f : .99f)
                                + ThreadLocalRandom.current().nextFloat() * (upper ? .16f : .14f);
                upper = !upper;
                return higherVoice ? pitch * 1.27f : pitch;
            }
            index -= count;
        }
        return 0;
    }

    boolean rotate(int delta) {
        if (!last() || labels.size() < 2) return false;
        selected = Math.floorMod(selected + delta, labels.size());
        tipPart = 0;
        return true;
    }

    private static Component move(float x) {
        // Waypoint stops at half pixels. Preserve the remaining eighths after each row.
        int units = Math.round(x * 8);
        int fraction = Math.floorMod(units, 4);
        Component base =
                Component.text(GlyphText.space((units - fraction) / 8f)).font(GlyphText.SPACE_FONT);
        return fraction == 0
                ? base
                : base.append(Component.text(Character.toString(0xe150 + fraction)).font(ART));
    }

    private static Component art(int glyph, float left, int advance) {
        return art(glyph, left, advance, glyph == 0xe100 || glyph == 0xe110 ? GRADIENT : WHITE);
    }

    private static Component art(int glyph, float left, int advance, TextColor tint) {
        return move(left)
                .append(
                        Component.text(Character.toString(glyph), tint)
                                .font(ART)
                                .shadowColor(ShadowColor.none()))
                .append(move(-left - advance));
    }

    private static Component row(int id, float center, String text, TextColor color) {
        int size = id == 60 ? 9 : id == 120 ? 7 : 8;
        float w = width(text, size);
        float start = Math.round((center - w / 2) * 8) / 8f;
        return move(start)
                .append(Component.text(text, color).font(Key.key("harbor:speech/row" + id)))
                .append(move(-start - w));
    }

    record Hint(int icon, int advance, String label, float left) {
        float textLeft() {
            return left + advance - 1 + 3;
        }

        float right() {
            return textLeft() + width(label, 7);
        }
    }

    List<Hint> hints(boolean many, boolean menu) {
        if (labels.isEmpty()) return List.of();
        List<Hint> items = new ArrayList<>(3);
        if (many || priorPage || page > 0) addHint(items, 0xeba2, 8, many ? select : previous, 40);
        if (!dismissOnly())
            addHint(
                    items,
                    0xeba4,
                    8,
                    menu ? confirm : !last() || nextOnly ? next : labels.getFirst(),
                    46);
        addHint(items, 0xeba3, 9, close, 52);
        if (items.isEmpty()) return items;
        float center = Math.round(items.getLast().right() * 4) / 8f;
        items.replaceAll(h -> new Hint(h.icon, h.advance, h.label, h.left - center));
        return items;
    }

    private static void addHint(List<Hint> items, int icon, int advance, String label, int limit) {
        if (label.isBlank()) return;
        float start = items.isEmpty() ? 0 : items.getLast().right() + 12;
        items.add(new Hint(icon, advance, fit(label, 7, limit), start));
    }

    private static final int[] MENU_ROWS = {1, 2, 0, 12, 24, 36, 48};
    private static final int LEFT = 118;
    private static final int CENTER = LEFT + 60;

    // Keep the exact same client glyph advances on every tick. A balanced pair of
    // space runs moves only the unrevealed suffix outside the viewport.
    static final String HIDE = GlyphText.space(512).repeat(16);
    static final String RETURN = GlyphText.space(-512).repeat(16);

    // Only the choices move. Encode the panel height in 128 px steps outside the screen,
    // on the opposite side from the hidden typewriter suffix. Restore the pen after each group.
    private static Component menuOffset(int rows, boolean restore) {
        return Component.text(restore ? HIDE : RETURN)
                .font(GlyphText.SPACE_FONT)
                .append(move((restore ? 128 : -128) * (rows - 1)));
    }

    private Component speechRow(int id, String full, int visible) {
        int split =
                full.offsetByCodePoints(
                        0, Math.clamp(visible, 0, full.codePointCount(0, full.length())));
        float w = width(full, 8);
        float start = Math.round(-w * 4) / 8f;
        Key font = Key.key("harbor:speech/row" + id);
        return move(start)
                .append(visibleText(full, split, font))
                .append(Component.text(HIDE).font(GlyphText.SPACE_FONT))
                .append(Component.text(full.substring(split), WHITE).font(font))
                .append(Component.text(RETURN).font(GlyphText.SPACE_FONT))
                .append(move(-start - w));
    }

    Component render() {
        return render(false);
    }

    Component render(boolean dimClose) {
        var out = Component.text();
        // Tile at native GUI resolution. Keep icons ahead of all variable-width text.
        for (int tile = -504; tile < 504; tile += 252) {
            out.append(art(0xe100, tile, 253));
            out.append(art(0xe110, tile, 253));
        }
        boolean many = last() && labels.size() > 1;
        boolean menu = numbered();
        int visible = Math.min(VISIBLE, labels.size());
        int start = menuStart();
        int first = MENU_ROWS.length - visible;
        boolean header = menu && !menuTitle.isBlank();
        int rows = visible + (header ? 1 : 0);
        if (menu) {
            out.append(menuOffset(rows, false));
            out.append(art(0xe120 + rows, LEFT, 121));
            out.append(art(0xe130 + first + selected - start, LEFT, 121));
            out.append(menuOffset(rows, true));
        }
        var controls = hints(many, menu);
        for (Hint h : controls)
            out.append(art(h.icon, h.left, h.advance, dimClose && h.icon == 0xeba3 ? DIM : WHITE));
        String heading = title.isBlank() ? name : title + " " + name;
        if (!heading.isBlank()) {
            boolean wide = width(heading, 9) > 54;
            out.append(wide ? art(0xe111, -48, 97) : art(0xe101, -30, 61));
            String clipped =
                    width(heading, 9) <= 91 ? heading : fit(name.isBlank() ? heading : name, 9, 91);
            if (!title.isBlank() && clipped.equals(heading)) {
                out.append(row(60, -width(" " + name, 9) / 2, title, AQUA));
                out.append(row(60, width(title + " ", 9) / 2, name, WHITE));
            } else out.append(row(60, 0, clipped, WHITE));
        }
        boolean two = page * 2 + 1 < lines.size();
        if (page * 2 < lines.size()) {
            String firstLine = lines.get(page * 2);
            out.append(speechRow(two ? 74 : 86, firstLine, revealed));
            if (two)
                out.append(
                        speechRow(
                                98,
                                lines.get(page * 2 + 1),
                                revealed - firstLine.codePointCount(0, firstLine.length())));
        }
        if (labels.isEmpty()) return out.build();
        if (menu) {
            out.append(menuOffset(rows, false));
            if (header) out.append(row(MENU_ROWS[first - 1], CENTER, fit(menuTitle, 8, 110), GOLD));
            for (int i = start; i < start + visible; i++) {
                String label = labels.get(i);
                if (header) label = label.replaceFirst("^[?!◀] +", "");
                int slot = i - start;
                int panelRow = first + slot;
                int key = 0xe160 + (panelRow - 1) * VISIBLE + slot;
                if (i == selected) out.append(art(0xe140 + panelRow, LEFT + 4, 4));
                out.append(art(key, LEFT + 9, 9));
                out.append(
                        row(
                                MENU_ROWS[panelRow],
                                CENTER + 7,
                                fit(label, 8, CHOICE_WIDTH),
                                i == selected ? AQUA : WHITE));
            }
            out.append(menuOffset(rows, true));
        }
        String tip = note();
        if (!tip.isBlank()) out.append(row(110, 0, tip, GOLD));
        for (Hint h : controls)
            out.append(row(120, h.textLeft() + width(h.label, 7) / 2, h.label, WHITE));
        return out.build();
    }
}
