package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * The chat room screen of Sora Talk: a six row chest screen whose upper five rows are one paper
 * panel (pack font {@code harbor:talk}) with the conversation written on it by the title, one line
 * per font {@code harbor:talk_line_<n>} (the same text font moved down by one line each). New
 * messages and read receipts swap the title in place without moving the cursor ({@link
 * TalkPackets}). The bottom row has the buttons. Main thread.
 */
final class TalkScreen extends Menu implements BareScreen {

    static final Key PANEL_FONT = Key.key("harbor", "talk");

    /** Message lines on the panel (line fonts 1..LINES; font 0 is the header). */
    static final int LINES = 8;

    /** Left margin and width of the text from where the title starts (GUI pixels). */
    static final double LEFT = 3;

    static final double WIDTH = 152;

    static final TextColor HEADER = TextColor.color(0x4A3828);
    static final TextColor HEADER_SUB = TextColor.color(0x8A6A4A);

    private static final TalkLayout LAYOUT = new TalkLayout(WIDTH, GlyphText::width);

    private final UUID viewer;
    private final TalkStore.Room room;
    private final Component header;
    private final List<TalkStore.Msg> messages;
    private final Map<UUID, Long> lastRead = new HashMap<>();
    private boolean more;
    private int scroll;
    private Component band = Component.empty();
    private final Component ownTitle;

    private TalkScreen(
            Component title,
            UUID viewer,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean more) {
        super(title, 6);
        this.ownTitle = title;
        this.viewer = viewer;
        this.room = room;
        this.header = header;
        this.messages = new ArrayList<>(messages);
        this.more = more;
        for (TalkStore.Member m : room.members()) {
            lastRead.put(m.uuid(), m.lastRead());
        }
    }

    static TalkScreen create(
            UUID viewer,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean more) {
        Map<UUID, Long> read = new HashMap<>();
        for (TalkStore.Member m : room.members()) {
            read.put(m.uuid(), m.lastRead());
        }
        List<TalkLayout.Line> lines =
                window(LAYOUT.layout(messages, viewer, read, names(room), 999), 0);
        return new TalkScreen(compose(header, lines), viewer, room, header, messages, more);
    }

    /** Names only help in group rooms: a DM or bottle room has one other person. */
    private static boolean names(TalkStore.Room room) {
        return TalkStore.GROUP.equals(room.kind());
    }

    long roomId() {
        return room.id();
    }

    TalkStore.Room room() {
        return room;
    }

    UUID viewer() {
        return viewer;
    }

    boolean hasMore() {
        return more;
    }

    long oldestId() {
        return messages.isEmpty() ? Long.MAX_VALUE : messages.getFirst().id();
    }

    long newestId() {
        return messages.isEmpty() ? 0 : messages.getLast().id();
    }

    /** Remembers the band Core put in front of the title when the screen opened. */
    void captureBand(Player player) {
        Component shown = player.getOpenInventory().title();
        if (!shown.equals(ownTitle) && shown.children().size() == 2) {
            band = shown.children().getFirst();
        }
    }

    // ------------------------------------------------------------------ changes

    void append(TalkStore.Msg m) {
        if (messages.stream().noneMatch(x -> x.id() == m.id())) {
            messages.add(m);
        }
    }

    void prepend(List<TalkStore.Msg> older, boolean hasMore) {
        messages.addAll(0, older);
        more = hasMore;
    }

    void read(UUID member, long upTo) {
        lastRead.merge(member, upTo, Math::max);
    }

    /** Moves the view up (positive) or down; 0 = newest. */
    boolean scroll(int lines) {
        int total = LAYOUT.layout(messages, viewer, lastRead, names(room), 999).size();
        int max = Math.max(0, total - LINES);
        int next = Math.clamp(scroll + lines, 0, max);
        boolean moved = next != scroll;
        scroll = next;
        return moved;
    }

    /** Whether the view is at the top of what is loaded. */
    boolean atTop() {
        int total = LAYOUT.layout(messages, viewer, lastRead, names(room), 999).size();
        return scroll >= Math.max(0, total - LINES);
    }

    boolean atBottom() {
        return scroll == 0;
    }

    void redraw(Player player) {
        List<TalkLayout.Line> lines =
                window(LAYOUT.layout(messages, viewer, lastRead, names(room), 999), scroll);
        TalkPackets.retitle(player, Component.empty().append(band).append(compose(header, lines)));
    }

    // ------------------------------------------------------------------ drawing

    private static List<TalkLayout.Line> window(List<TalkLayout.Line> all, int scroll) {
        int end = Math.max(0, all.size() - scroll);
        int start = Math.max(0, end - LINES);
        return all.subList(start, end);
    }

    static Component compose(Component header, List<TalkLayout.Line> lines) {
        Component out =
                Component.text("", NamedTextColor.WHITE)
                        .font(PANEL_FONT)
                        .shadowColor(ShadowColor.none());
        Component title = Component.empty().append(out);
        title = title.append(placed(header, GlyphText.width(header), LEFT, 0));
        // Lines fill the panel from the bottom, like a chat
        int first = LINES - lines.size() + 1;
        for (int i = 0; i < lines.size(); i++) {
            TalkLayout.Line line = lines.get(i);
            double x =
                    switch (line.align()) {
                        case LEFT -> LEFT;
                        case RIGHT -> LEFT + WIDTH - line.width();
                        case CENTER -> LEFT + (WIDTH - line.width()) / 2;
                    };
            title = title.append(placed(line.text(), line.width(), x, first + i));
        }
        return title;
    }

    /** Text at x on line n, with the pen moved back to where it started. */
    private static Component placed(Component text, double width, double x, int n) {
        return Component.empty()
                .append(space(x))
                .append(
                        text.font(Key.key("harbor", "talk_line_" + n))
                                .shadowColor(ShadowColor.none()))
                .append(space(-(x + width)));
    }

    private static Component space(double pixels) {
        return Component.text(GlyphText.space((float) pixels)).font(GlyphText.SPACE_FONT);
    }
}
