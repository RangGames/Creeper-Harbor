package wiki.creeper.harbor.social.talk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jspecify.annotations.Nullable;

/**
 * Lays Sora Talk messages out as the lines of the chat room screen, as in KakaoTalk: the viewer's
 * own messages on the right (with the count of members who have not read them yet), others' on the
 * left under a line with their head and name, notices in the middle. The name line is left out when
 * the same person spoke just before. Long messages wrap at the screen width. The last lines win, so
 * the newest message sits at the bottom. Pure logic; widths come from {@code width}.
 */
public final class TalkLayout {

    /** Where a line sits. */
    public enum Align {
        LEFT,
        RIGHT,
        CENTER
    }

    /**
     * A laid out line and its width in GUI pixels. {@code head}: the player whose head is drawn at
     * the left of this line (a name line). Left lines start {@link #INDENT} in.
     */
    public record Line(Component text, double width, Align align, @Nullable UUID head) {
        public Line(Component text, double width, Align align) {
            this(text, width, align, null);
        }
    }

    // Every color keeps a channel above 63: the pack's text shader drops darker text as a shadow
    static final TextColor MINE = TextColor.color(0x2B4A7A);
    static final TextColor THEIRS = TextColor.color(0x4A3828);
    static final TextColor NAME = TextColor.color(0x8A6A4A);
    static final TextColor NOTICE = TextColor.color(0x8A7A66);
    static final TextColor UNREAD = TextColor.color(0xC08A10);

    /** Left lines start this far in, past the head (8 px) and a gap. */
    public static final double INDENT = 10;

    /** A new name line once the same person has been quiet this long. */
    private static final Duration REGROUP = Duration.ofMinutes(5);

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
     */
    public List<Line> layout(
            List<TalkStore.Msg> messages, UUID viewer, Map<UUID, Long> lastRead, int lines) {
        List<Line> out = new ArrayList<>();
        TalkStore.Msg previous = null;
        for (TalkStore.Msg m : messages) {
            out.addAll(message(m, previous, viewer, lastRead));
            previous = m;
        }
        return out.size() <= lines ? out : out.subList(out.size() - lines, out.size());
    }

    List<Line> message(
            TalkStore.Msg m,
            TalkStore.@Nullable Msg previous,
            UUID viewer,
            Map<UUID, Long> lastRead) {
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
        if (!sameSpeaker(previous, sender, m)) {
            Component name = Component.text(m.senderName(), NAME);
            out.add(new Line(name, width.applyAsDouble(name), Align.LEFT, sender));
        }
        for (String part : wrap(m.body(), maxWidth - INDENT)) {
            Component c = Component.text(part, THEIRS);
            out.add(new Line(c, width.applyAsDouble(c), Align.LEFT));
        }
        return out;
    }

    /** Whether the message follows on from the same person's last one without a name line. */
    private static boolean sameSpeaker(
            TalkStore.@Nullable Msg previous, UUID sender, TalkStore.Msg m) {
        return previous != null
                && sender.equals(previous.sender())
                && Duration.between(previous.at(), m.at()).compareTo(REGROUP) < 0;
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

    /** Preview lengths are in Unicode code points so a cut never leaves half an emoji. */
    static String preview(String message, int count) {
        return message.codePointCount(0, message.length()) <= count
                ? message
                : message.substring(0, message.offsetByCodePoints(0, count)) + "…";
    }
}
