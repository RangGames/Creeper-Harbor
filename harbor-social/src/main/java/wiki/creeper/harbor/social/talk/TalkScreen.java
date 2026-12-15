package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuLore;
import wiki.creeper.harbor.core.gui.UiIcons;

/**
 * The chat room screen of Sora Talk: a six row chest screen drawn as one paper panel (pack font
 * {@code harbor:talk}) from the top down to the player's hotbar row, with the conversation written
 * on it by the title, one line per font {@code harbor:talk_line_<n>} (the same text font moved down
 * by one line each). The client sees no items but the button bar in the hotbar row ({@link
 * TalkPackets}); its clicks come through {@link TalkBarListener}. New messages and read receipts
 * swap the title in place without moving the cursor.
 *
 * <p>Heads before names are player head text objects at the end of the title, coloured (254, 252,
 * y): the pack's text shader moves them to the left of the line y pixels below the title (text.vsh,
 * Harbor-Social talk heads). Main thread.
 */
final class TalkScreen extends Menu implements BareScreen {

    static final Key PANEL_FONT = Key.key("harbor", "talk");

    /** Message lines on the panel (line fonts 1..LINES; font 0 is the header). */
    static final int LINES = 17;

    /** Left margin and width of the text from where the title starts (GUI pixels). */
    static final double LEFT = 3;

    static final double WIDTH = 152;

    /** Pitch of the line fonts and the top of line 1's head below the title (GUI pixels). */
    static final int PITCH = 10;

    static final int HEAD_TOP = 15;

    /** First raw slot of the button bar (the player's hotbar row). */
    static final int BAR = 81;

    static final TextColor HEADER = TextColor.color(0x4A3828);
    static final TextColor HEADER_SUB = TextColor.color(0x8A6A4A);

    private static final TalkLayout LAYOUT = new TalkLayout(WIDTH, GlyphText::width);

    private record Button(ItemStack item, Consumer<InventoryClickEvent> handler) {}

    private final UUID viewer;
    private TalkStore.Room room;
    private Component header;
    private final List<TalkStore.Msg> messages;
    private final Map<UUID, Long> lastRead = new HashMap<>();
    private final Map<Integer, Button> bar = new HashMap<>();
    private boolean more;
    private int scroll;

    private TalkScreen(
            Component title,
            UUID viewer,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean more) {
        super(title, 6);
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
        List<TalkLayout.Line> lines = window(LAYOUT.layout(messages, viewer, read, 999), 0);
        return new TalkScreen(compose(header, lines), viewer, room, header, messages, more);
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

    // ------------------------------------------------------------------ button bar

    /** Puts a button in the bar (0..8, the hotbar row). Before the screen opens. */
    void barButton(int index, ItemStack item, Consumer<InventoryClickEvent> handler) {
        bar.put(index, new Button(MenuLore.wrap(UiIcons.style(item, 45 + index)), handler));
    }

    /** Handles a click on a bar slot; false if there is no button there. */
    boolean barClick(int rawSlot, InventoryClickEvent event) {
        Button b = bar.get(rawSlot - BAR);
        if (b == null) {
            return false;
        }
        b.handler().accept(event);
        return true;
    }

    @Override
    public void open(Player player) {
        List<ItemStack> view = new ArrayList<>(TalkPackets.SLOTS);
        for (int raw = 0; raw < TalkPackets.SLOTS; raw++) {
            Button b = bar.get(raw - BAR);
            view.add(b == null ? ItemStack.empty() : b.item());
        }
        // In place before the open packets go out, so the player's items never show
        TalkPackets.listen(player, this, view);
        super.open(player);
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

    /** Replaces the header line (redraw after). */
    void header(Component header) {
        this.header = header;
    }

    /** A reloaded room (members, owner, title); redraw after. */
    void refresh(TalkStore.Room room) {
        this.room = room;
        TalkLive.members(lastRead, room);
    }

    void read(UUID member, long upTo) {
        lastRead.merge(member, upTo, Math::max);
    }

    /** Moves the view up (positive) or down; 0 = newest. */
    boolean scroll(int lines) {
        int total = LAYOUT.layout(messages, viewer, lastRead, 999).size();
        int max = Math.max(0, total - LINES);
        int next = Math.clamp(scroll + lines, 0, max);
        boolean moved = next != scroll;
        scroll = next;
        return moved;
    }

    /** Whether the view is at the top of what is loaded. */
    boolean atTop() {
        int total = LAYOUT.layout(messages, viewer, lastRead, 999).size();
        return scroll >= Math.max(0, total - LINES);
    }

    boolean atBottom() {
        return scroll == 0;
    }

    void redraw(Player player) {
        List<TalkLayout.Line> lines =
                window(LAYOUT.layout(messages, viewer, lastRead, 999), scroll);
        TalkPackets.retitle(player, compose(header, lines));
    }

    // ------------------------------------------------------------------ drawing

    private static List<TalkLayout.Line> window(List<TalkLayout.Line> all, int scroll) {
        int end = Math.max(0, all.size() - scroll);
        int start = Math.max(0, end - LINES);
        return all.subList(start, end);
    }

    static Component compose(Component header, List<TalkLayout.Line> lines) {
        Component out =
                Component.text("\uE000\uE001\uE002", NamedTextColor.WHITE)
                        .font(PANEL_FONT)
                        .shadowColor(ShadowColor.none());
        Component title = Component.empty().append(out);
        title = title.append(placed(header, GlyphText.width(header), LEFT, 0));
        // Lines fill the panel from the bottom, like a chat
        int first = LINES - lines.size() + 1;
        List<Component> heads = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            TalkLayout.Line line = lines.get(i);
            int n = first + i;
            double x =
                    switch (line.align()) {
                        case LEFT -> LEFT + TalkLayout.INDENT;
                        case RIGHT -> LEFT + WIDTH - line.width();
                        case CENTER -> LEFT + (WIDTH - line.width()) / 2;
                    };
            title = title.append(placed(line.text(), line.width(), x, n));
            UUID head = line.head();
            if (head != null) {
                heads.add(head(head, HEAD_TOP + PITCH * (n - 1)));
            }
        }
        // Last: a head's advance is not known exactly, and the shader places it anyway
        for (Component h : heads) {
            title = title.append(h);
        }
        return title;
    }

    /** A head the shader moves to the left of the line whose top is {@code y} below the title. */
    private static Component head(UUID player, int y) {
        return Component.object(ObjectContents.playerHead(player))
                .color(TextColor.color(254, 252, y))
                .shadowColor(ShadowColor.none());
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
