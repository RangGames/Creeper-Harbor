package wiki.creeper.harbor.social.talk;

import io.lettuce.core.SetArgs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.core.api.GlyphText;

/**
 * Sora Talk switched on (proposed): one room shown at the bottom right of the screen while playing
 * ({@link TalkHud}), whose new messages appear there and are read at once, and to which the
 * player's chat lines go instead of the public chat. Which room is on, or was on last, is kept in
 * Redis {@code harbor:social:talk:live:<uuid>} = {@code on|<room>} or {@code off|<room>}, so it
 * follows the player to other servers. Main thread, except {@link #chatRoom}.
 */
final class TalkLive {

    private static final String KEY = "harbor:social:talk:live:";

    /** How long the Redis entry lives without a change (seconds, proposed). */
    private static final long KEY_TTL = 60L * 60 * 24 * 30;

    /** Messages kept for the panel (more than it shows: long ones wrap). */
    private static final int KEEP = 40;

    private static final TalkLayout LAYOUT = new TalkLayout(TalkHudLine.WIDTH, GlyphText::width);

    private static final class State {
        TalkStore.Room room;
        Component header;
        final List<TalkStore.Msg> messages;
        final Map<UUID, Long> lastRead = new HashMap<>();

        State(TalkStore.Room room, Component header, List<TalkStore.Msg> messages) {
            this.room = room;
            this.header = header;
            this.messages = new ArrayList<>(messages);
            for (TalkStore.Member m : room.members()) {
                lastRead.put(m.uuid(), m.lastRead());
            }
        }
    }

    /** What Redis says about a player: on or off, and the room. */
    record Saved(boolean on, long room) {}

    private final Redis redis;
    private final TalkHud hud = new TalkHud();
    private final Map<UUID, State> states = new HashMap<>();
    private final Map<UUID, Long> chatRooms = new ConcurrentHashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    TalkLive(Redis redis) {
        this.redis = redis;
    }

    /** The room that is on, if any. */
    TalkStore.@Nullable Room room(UUID player) {
        State s = states.get(player);
        return s == null ? null : s.room;
    }

    /** Players whose switched on room is a 1:1 room with {@code other}. */
    List<UUID> viewersWith(UUID other) {
        List<UUID> out = new ArrayList<>();
        for (Map.Entry<UUID, State> e : states.entrySet()) {
            TalkStore.Member m = TalkStatus.partner(e.getValue().room, e.getKey());
            if (m != null && m.uuid().equals(other)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    /** Replaces the header of the room that is on (redraw after). */
    void header(UUID player, Component header) {
        State s = states.get(player);
        if (s != null) {
            s.header = header;
        }
    }

    /** A reloaded room (members, owner, title) for the player who has it on; redraw after. */
    boolean refresh(UUID player, TalkStore.Room room, Component header) {
        State s = states.get(player);
        if (s == null || s.room.id() != room.id()) {
            return false;
        }
        s.room = room;
        s.header = header;
        members(s.lastRead, room);
        return true;
    }

    /**
     * Takes the members' read marks of a reloaded room: newcomers count, those who left no longer
     * do (else their stale mark keeps the unread count up for good).
     */
    static void members(Map<UUID, Long> lastRead, TalkStore.Room room) {
        java.util.Set<UUID> now = new java.util.HashSet<>();
        for (TalkStore.Member m : room.members()) {
            now.add(m.uuid());
            lastRead.merge(m.uuid(), m.lastRead(), Math::max);
        }
        lastRead.keySet().retainAll(now);
    }

    /** The room the player's chat lines go to, if any (any thread). */
    @Nullable Long chatRoom(UUID player) {
        return chatRooms.get(player);
    }

    /** The room that was on last on this server (on or off now), if any. */
    @Nullable Long last(UUID player) {
        return last.get(player);
    }

    /** Switches the room on (or swaps it) and draws it. */
    void on(Player player, TalkStore.Room room, Component header, List<TalkStore.Msg> messages) {
        UUID id = player.getUniqueId();
        states.put(id, new State(room, header, trim(messages)));
        chatRooms.put(id, room.id());
        last.put(id, room.id());
        save(id, true, room.id());
        redraw(player);
    }

    /** Switches it off (the panel goes away; chat goes to the public chat again). */
    void off(Player player) {
        UUID id = player.getUniqueId();
        State s = states.remove(id);
        chatRooms.remove(id);
        hud.hide(player);
        if (s != null) {
            save(id, false, s.room.id());
        }
    }

    /** A new message for a member: true if the room is on for them (and it was added). */
    boolean append(UUID member, long room, TalkStore.Msg m) {
        State s = states.get(member);
        if (s == null || s.room.id() != room) {
            return false;
        }
        if (s.messages.stream().noneMatch(x -> x.id() == m.id())) {
            s.messages.add(m);
            if (s.messages.size() > KEEP) {
                s.messages.subList(0, s.messages.size() - KEEP).clear();
            }
        }
        return true;
    }

    /** A read receipt: true if the room is on for {@code member} (redraw then). */
    boolean read(UUID member, long room, UUID reader, long upTo) {
        State s = states.get(member);
        if (s == null || s.room.id() != room) {
            return false;
        }
        s.lastRead.merge(reader, upTo, Math::max);
        return true;
    }

    /** Newest message id of the room that is on (0 if none). */
    long newestId(UUID player) {
        State s = states.get(player);
        return s == null || s.messages.isEmpty() ? 0 : s.messages.getLast().id();
    }

    void redraw(Player player) {
        State s = states.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        List<TalkLayout.Line> lines =
                TalkHudLine.window(
                        LAYOUT.layout(
                                s.messages,
                                player.getUniqueId(),
                                s.lastRead,
                                TalkHudLine.LINES * 4));
        hud.show(player, TalkHudLine.compose(s.header, GlyphText.width(s.header), lines));
    }

    /** What Redis remembers for the player (empty if nothing). */
    CompletableFuture<Optional<Saved>> saved(UUID player) {
        return redis.connection()
                .async()
                .get(KEY + player)
                .toCompletableFuture()
                .thenApply(TalkLive::decode);
    }

    /** Remembers the room that was on, for the toggle command on this server. */
    void remember(UUID player, long room) {
        last.put(player, room);
    }

    void quit(UUID player) {
        states.remove(player);
        chatRooms.remove(player);
        last.remove(player);
        hud.quit(player);
    }

    void stop() {
        hud.stop();
    }

    private void save(UUID player, boolean on, long room) {
        var _ =
                redis.connection()
                        .async()
                        .set(
                                KEY + player,
                                (on ? "on|" : "off|") + room,
                                SetArgs.Builder.ex(KEY_TTL));
    }

    private static Optional<Saved> decode(@Nullable String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String[] p = raw.split("\\|", 2);
        if (p.length < 2) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Saved(p[0].equals("on"), Long.parseLong(p[1])));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static List<TalkStore.Msg> trim(List<TalkStore.Msg> messages) {
        return messages.size() <= KEEP
                ? messages
                : messages.subList(messages.size() - KEEP, messages.size());
    }
}
