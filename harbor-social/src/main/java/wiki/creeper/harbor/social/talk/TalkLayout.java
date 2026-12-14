package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/**
 * Lays Sora Talk messages out as the lines of the chat room screen: the viewer's own messages on
 * the right (with the count of members who have not read them yet, as in KakaoTalk), others' on the
 * left (after their name in group rooms), notices in the middle. Long messages wrap at the screen
 * width. The last lines win, so the newest message sits at the bottom. Pure logic; widths come from
 * {@code width}.
 */
public final class TalkLayout {

    /** Where a line sits. */
    public enum Align {
        LEFT,
        RIGHT,
        CENTER
    }

    /** A laid out line and its width in GUI pixels. */
    public record Line(Component text, double width, Align align) {}

    static final TextColor MINE = TextColor.color(0x2B4A7A);
    // Every color keeps a channel above 63: the pack's text shader drops darker text as a shadow
    static final TextColor THEIRS = TextColor.color(0x4A3828);
    static final TextColor NAME = TextColor.color(0x8A6A4A);
    static final TextColor NOTICE = TextColor.color(0x8A7A66);
    static final TextColor UNREAD = TextColor.color(0xC08A10);

    private final double maxWidth;
    private final ToDoubleFunction<Component> width;

    /**
     * @param maxWidth line width in GUI pixels
     * @param width width of a component in GUI pixels
     */
    public TalkLayout(double maxWidth, ToDoubleFunction<Component> width) {
        this.maxWidth = maxWidth;
        this.width = width;
    }

    /**
     * The last {@code lines} lines of these messages (oldest first).
     *
     * @param lastRead how far each member has read (for the unread counts of the viewer's messages)
     * @param names whether others' messages start with their name (group rooms)
     */
    public List<Line> layout(
            List<TalkStore.Msg> messages,
            UUID viewer,
            Map<UUID, Long> lastRead,
            boolean names,
            int lines) {
        List<Line> out = new ArrayList<>();
        for (TalkStore.Msg m : messages) {
            out.addAll(message(m, viewer, lastRead, names));
        }
        return out.size() <= lines ? out : out.subList(out.size() - lines, out.size());
    }

    List<Line> message(TalkStore.Msg m, UUID viewer, Map<UUID, Long> lastRead, boolean names) {
        List<Line> out = new ArrayList<>();
        UUID sender = m.sender();
        if (sender == null) {
            for (String part : wrap(m.body(), maxWidth)) {
                Component c = Component.text(part, NOTICE);
                out.add(new Line(c, width.applyAsDouble(c), Align.CENTER));
            }
            return out;
        }
        if (sender.equals(viewer)) {
            long unread =
                    lastRead.entrySet().stream()
                            .filter(e -> !e.getKey().equals(viewer) && e.getValue() < m.id())
                            .count();
            Component mark = unread > 0 ? Component.text(unread + " ", UNREAD) : Component.empty();
            double markWidth = width.applyAsDouble(mark);
            List<String> parts = wrap(m.body(), maxWidth - markWidth);
            for (int i = 0; i < parts.size(); i++) {
                Component body = Component.text(parts.get(i), MINE);
                // The unread count goes before the last line, next to where the message ends
                Component c =
                        i == parts.size() - 1 ? Component.empty().append(mark).append(body) : body;
                out.add(new Line(c, width.applyAsDouble(c), Align.RIGHT));
            }
            return out;
        }
        Component name = names ? Component.text(m.senderName() + "  ", NAME) : Component.empty();
        double nameWidth = width.applyAsDouble(name);
        List<String> parts = wrap(m.body(), maxWidth - nameWidth);
        for (int i = 0; i < parts.size(); i++) {
            Component body = Component.text(parts.get(i), THEIRS);
            Component c = i == 0 ? Component.empty().append(name).append(body) : body;
            out.add(new Line(c, width.applyAsDouble(c), Align.LEFT));
        }
        return out;
    }

    /** Splits text into pieces no wider than {@code max}, at spaces where possible. */
    List<String> wrap(String text, double max) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        int lastSpace = -1;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int len = Character.charCount(cp);
            line.appendCodePoint(cp);
            if (cp == ' ') {
                lastSpace = line.length() - 1;
            }
            if (width.applyAsDouble(Component.text(line.toString())) > max && line.length() > len) {
                String keep;
                String rest;
                if (lastSpace > 0) {
                    keep = line.substring(0, lastSpace);
                    rest = line.substring(lastSpace + 1);
                } else {
                    keep = line.substring(0, line.length() - len);
                    rest = line.substring(line.length() - len);
                }
                out.add(keep);
                line.setLength(0);
                line.append(rest);
                lastSpace = -1;
            }
            i += len;
        }
        if (!line.isEmpty() || out.isEmpty()) {
            out.add(line.toString());
        }
        return out;
    }
}
