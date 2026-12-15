package wiki.creeper.harbor.social.talk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Sora Talk: opening rooms, sending, and delivering messages and read receipts to whichever server
 * the members are on. A member looking at the room sees the message appear (and reads it at once);
 * others get a short notice above the hotbar and a sound. Main thread.
 */
public final class TalkService {

    /** Messages loaded per page of a room. */
    private static final int PAGE = 30;

    /** Characters of a room title (social_room.name). */
    public static final int TITLE_MAX = 24;

    private final Social social;
    private final TalkStore store;
    private final Presence presence;
    private final FriendService friends;
    private final Map<UUID, TalkScreen> viewing = new HashMap<>();

    /** How long chat box mode waits for the line. */
    private static final long CHAT_BOX_MILLIS = 120_000;

    private record ChatBox(long room, long until) {}

    /** Players whose next chat line goes to a room (read from the chat threads). */
    private final Map<UUID, ChatBox> chatBox = new ConcurrentHashMap<>();

    private ProfileOpener profiles = (viewer, target) -> {};

    /** Opens someone's profile (set after the profile screen exists). */
    @FunctionalInterface
    public interface ProfileOpener {
        void open(Player viewer, PlayerRef target);
    }

    public TalkService(Social social, TalkStore store, Presence presence, FriendService friends) {
        this.social = social;
        this.store = store;
        this.presence = presence;
        this.friends = friends;
    }

    public void profiles(ProfileOpener opener) {
        this.profiles = opener;
    }

    public TalkStore store() {
        return store;
    }

    Social social() {
        return social;
    }

    FriendService friends() {
        return friends;
    }

    // ------------------------------------------------------------------ opening

    /** Opens (making it if needed) the 1:1 room with someone. */
    public void openDm(Player player, PlayerRef other) {
        if (other.uuid().equals(player.getUniqueId())) {
            social.send(player, "social.talk.self");
            return;
        }
        social.then(
                player,
                friends.store().blockedEither(player.getUniqueId(), other.uuid()),
                blocked -> {
                    if (blocked) {
                        social.send(player, "social.talk.blocked");
                        return;
                    }
                    social.then(
                            player,
                            store.dm(player.getUniqueId(), other.uuid()),
                            room -> openRoom(player, room));
                });
    }

    private record Loaded(Optional<TalkStore.Room> room, List<TalkStore.Msg> messages) {}

    /** Opens a room the player is in, at the newest message. */
    public void openRoom(Player player, long roomId) {
        UUID self = player.getUniqueId();
        CompletableFuture<Optional<TalkStore.Room>> room = store.room(roomId, self);
        CompletableFuture<List<TalkStore.Msg>> messages =
                store.messages(roomId, Long.MAX_VALUE, PAGE + 1);
        social.then(
                player,
                room.thenCombine(messages, Loaded::new),
                loaded -> {
                    Optional<TalkStore.Room> r = loaded.room();
                    List<TalkStore.Msg> m = loaded.messages();
                    if (r.isEmpty()) {
                        social.send(player, "social.talk.no_room");
                        return;
                    }
                    boolean more = m.size() > PAGE;
                    List<TalkStore.Msg> shown = more ? m.subList(1, m.size()) : m;
                    headerThen(
                            player, r.get(), header -> show(player, r.get(), header, shown, more));
                });
    }

    private void show(
            Player player,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean more) {
        TalkScreen screen = TalkScreen.create(player.getUniqueId(), room, header, messages, more);
        buttons(screen, player);
        screen.onClose(
                p -> {
                    if (viewing.get(p.getUniqueId()) == screen) {
                        viewing.remove(p.getUniqueId());
                        presence.force(p.getUniqueId(), null);
                    }
                });
        screen.open(player);
        viewing.put(player.getUniqueId(), screen);
        presence.force(player.getUniqueId(), Presence.TALKING);
        markRead(player, screen);
    }

    /** The header line: the other member and their status, or the room name and head count. */
    private void headerThen(
            Player player, TalkStore.Room room, java.util.function.Consumer<Component> then) {
        MessageService msg = social.api().messages();
        List<TalkStore.Member> others = room.others(player.getUniqueId());
        if (!TalkStore.named(room.kind()) && others.size() == 1) {
            TalkStore.Member other = others.getFirst();
            social.then(
                    player,
                    presence.lookup(other.uuid()),
                    where ->
                            then.accept(
                                    msg.get(
                                            room.kind().equals(TalkStore.BOTTLE)
                                                    ? "social.talk.header_bottle"
                                                    : "social.talk.header_dm",
                                            Social.name(other.name()),
                                            Placeholder.component(
                                                    "status",
                                                    msg.get(
                                                            "social.talk.status."
                                                                    + where.map(
                                                                                    Presence.Where
                                                                                            ::status)
                                                                            .orElse("offline"))))));
            return;
        }
        String name = room.name();
        then.accept(
                msg.get(
                        room.kind().equals(TalkStore.OPEN)
                                ? "social.talk.header_open"
                                : "social.talk.header_group",
                        Social.name(name == null ? "" : name),
                        Social.text("count", room.members().size())));
    }

    /** The button bar in the hotbar row: list, older, newest, chat box, input window, profile. */
    private void buttons(TalkScreen screen, Player player) {
        MessageService msg = social.api().messages();
        screen.barButton(
                0,
                Icons.of(Material.ARROW, msg.get("social.talk.btn_list"), List.of()),
                e -> player.performCommand("톡"));
        screen.barButton(
                2,
                Icons.of(Material.FEATHER, msg.get("social.talk.btn_older"), List.of()),
                e -> older(player, screen));
        screen.barButton(
                3,
                Icons.of(Material.CLOCK, msg.get("social.talk.btn_newest"), List.of()),
                e -> {
                    if (screen.scroll(-9999)) {
                        screen.redraw(player);
                    }
                });
        screen.barButton(
                4,
                Icons.of(
                        Material.WRITABLE_BOOK,
                        msg.get("social.talk.btn_chat"),
                        List.of(msg.get("social.talk.btn_chat_tip"))),
                e -> chatBox(player, screen.roomId()));
        screen.barButton(
                5,
                Icons.of(
                        Material.PAPER,
                        msg.get("social.talk.btn_write"),
                        List.of(msg.get("social.talk.btn_write_tip"))),
                e -> write(player, screen.roomId()));
        List<TalkStore.Member> others = screen.room().others(player.getUniqueId());
        if (TalkStore.named(screen.room().kind())) {
            if (mayRename(screen.room(), player.getUniqueId())) {
                screen.barButton(
                        6,
                        Icons.of(
                                Material.NAME_TAG,
                                msg.get("social.talk.btn_rename"),
                                List.of(msg.get("social.talk.btn_rename_tip"))),
                        e -> rename(player, screen.roomId()));
            }
            screen.barButton(
                    8,
                    Icons.of(Material.OAK_DOOR, msg.get("social.talk.btn_leave"), List.of()),
                    e -> leave(player, screen.roomId()));
        } else if (others.size() == 1) {
            TalkStore.Member other = others.getFirst();
            screen.barButton(
                    8,
                    Icons.head(
                            other.uuid(),
                            msg.get("social.talk.btn_profile", Social.name(other.name())),
                            List.of()),
                    e -> profiles.open(player, new PlayerRef(other.uuid(), other.name())));
        }
    }

    private void older(Player player, TalkScreen screen) {
        if (!screen.atTop()) {
            screen.scroll(TalkScreen.LINES - 2);
            screen.redraw(player);
            return;
        }
        if (!screen.hasMore()) {
            return;
        }
        social.then(
                player,
                store.messages(screen.roomId(), screen.oldestId(), PAGE + 1),
                m -> {
                    if (!screen.showing(player)) {
                        return;
                    }
                    boolean more = m.size() > PAGE;
                    screen.prepend(more ? m.subList(1, m.size()) : m, more);
                    screen.scroll(TalkScreen.LINES - 2);
                    screen.redraw(player);
                });
    }

    private void markRead(Player player, TalkScreen screen) {
        long upTo = screen.newestId();
        if (upTo <= 0) {
            return;
        }
        var _ = store.markRead(screen.roomId(), player.getUniqueId(), upTo);
        social.api()
                .bus()
                .publish(
                        SocialBus.READ,
                        new SocialBus.Read(
                                screen.roomId(),
                                player.getUniqueId() + "",
                                upTo,
                                screen.room().members().stream().map(m -> m.uuid() + "").toList()));
    }

    // ------------------------------------------------------------------ sending

    /** Asks for a message (Dialog input) and sends it, then shows the room again. */
    public void write(Player player, long roomId) {
        MessageService msg = social.api().messages();
        int max = social.balance().talkMax();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.write_title"),
                        List.of(),
                        msg.get("social.talk.write_label"),
                        "",
                        max,
                        false,
                        msg.get("social.talk.send"),
                        msg.get("social.cancel"),
                        text -> {
                            String body = ProfileMenu.clean(text, max);
                            if (body.isEmpty()) {
                                openRoom(player, roomId);
                                return;
                            }
                            send(player, roomId, body, () -> openRoom(player, roomId));
                        });
    }

    /**
     * Chat box input: closes the room and sends the player's next chat line (T, type, Enter) to it
     * instead of the public chat, then shows the room again. Ends after one line or on its own.
     */
    private void chatBox(Player player, long roomId) {
        long until = System.currentTimeMillis() + CHAT_BOX_MILLIS;
        chatBox.put(player.getUniqueId(), new ChatBox(roomId, until));
        player.closeInventory();
        social.send(player, "social.talk.chat_box");
    }

    /**
     * A chat line from {@code player} (any thread): true if it went to a room in chat box mode, so
     * the caller drops it from the public chat.
     */
    public boolean chatLine(Player player, String text) {
        ChatBox box = chatBox.remove(player.getUniqueId());
        if (box == null || box.until() < System.currentTimeMillis()) {
            return false;
        }
        String body = ProfileMenu.clean(text, social.balance().talkMax());
        social.main()
                .execute(
                        () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            if (body.isEmpty()) {
                                openRoom(player, box.room());
                                return;
                            }
                            send(player, box.room(), body, () -> openRoom(player, box.room()));
                        });
        return true;
    }

    /** Sends a text message to a room the player is in. */
    public void send(Player player, long roomId, String body, Runnable after) {
        UUID self = player.getUniqueId();
        social.then(
                player,
                store.room(roomId, self),
                room -> {
                    if (room.isEmpty()) {
                        social.send(player, "social.talk.no_room");
                        return;
                    }
                    List<TalkStore.Member> others = room.get().others(self);
                    CompletableFuture<Boolean> blocked =
                            !TalkStore.named(room.get().kind()) && others.size() == 1
                                    ? friends.store().blockedEither(self, others.getFirst().uuid())
                                    : CompletableFuture.completedFuture(false);
                    social.then(
                            player,
                            blocked,
                            isBlocked -> {
                                if (isBlocked) {
                                    social.send(player, "social.talk.blocked");
                                    return;
                                }
                                social.then(
                                        player,
                                        store.post(
                                                roomId,
                                                new PlayerRef(self, player.getName()),
                                                TalkStore.TEXT,
                                                body),
                                        m -> {
                                            publish(room.get(), m);
                                            after.run();
                                        });
                            });
                });
    }

    private void publish(TalkStore.Room room, TalkStore.Msg m) {
        social.api()
                .bus()
                .publish(
                        SocialBus.POSTED,
                        new SocialBus.Posted(
                                room.id(),
                                m.id(),
                                String.valueOf(m.sender()),
                                m.senderName(),
                                m.kind(),
                                m.body(),
                                room.members().stream().map(x -> x.uuid() + "").toList()));
    }

    /** Posts a notice line to a room (a member left, a room was made). */
    void notice(TalkStore.Room room, String body) {
        var _ =
                store.post(room.id(), null, TalkStore.SYSTEM, body)
                        .thenAcceptAsync(m -> publish(room, m), social.main());
    }

    private void leave(Player player, long roomId) {
        MessageService msg = social.api().messages();
        social.then(
                player,
                store.room(roomId, player.getUniqueId()),
                found -> {
                    if (found.isEmpty()) {
                        social.send(player, "social.talk.no_room");
                        return;
                    }
                    TalkStore.Room room = found.get();
                    boolean open = room.kind().equals(TalkStore.OPEN);
                    boolean owner = player.getUniqueId().equals(room.owner());
                    social.api()
                            .dialogs()
                            .confirm(
                                    player,
                                    msg.get("social.talk.leave_title"),
                                    List.of(
                                            msg.get(
                                                    !open
                                                            ? "social.talk.leave_body"
                                                            : owner
                                                                    ? "social.talk.leave_body_owner"
                                                                    : "social.talk.leave_body_open")),
                                    msg.get("social.yes"),
                                    msg.get("social.no"),
                                    yes -> {
                                        if (!yes) {
                                            openRoom(player, roomId);
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.leaveRoom(roomId, player.getUniqueId()),
                                                next -> {
                                                    notice(
                                                            room,
                                                            plain(
                                                                    "social.talk.left",
                                                                    Social.name(player.getName())));
                                                    next.ifPresent(
                                                            m ->
                                                                    notice(
                                                                            room,
                                                                            plain(
                                                                                    "social.talk.owner_changed",
                                                                                    Social.name(
                                                                                            m
                                                                                                    .name()))));
                                                    social.send(
                                                            player,
                                                            open
                                                                    ? "social.talk.left_open"
                                                                    : "social.talk.left_done");
                                                });
                                    });
                });
    }

    /** Plain text of a message (notice lines are stored as plain text). */
    private String plain(
            String key,
            net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        return PlainTextComponentSerializer.plainText()
                .serialize(social.api().messages().get(key, resolvers));
    }

    // ------------------------------------------------------------------ named rooms

    /** Group rooms: any member renames; open chat: only the owner. */
    private static boolean mayRename(TalkStore.Room room, UUID self) {
        return room.kind().equals(TalkStore.GROUP)
                || (room.kind().equals(TalkStore.OPEN) && self.equals(room.owner()));
    }

    /** Asks for a new room title (Dialog input), renames, posts a notice, shows the room. */
    void rename(Player player, long roomId) {
        MessageService msg = social.api().messages();
        social.then(
                player,
                store.room(roomId, player.getUniqueId()),
                found -> {
                    if (found.isEmpty()) {
                        social.send(player, "social.talk.no_room");
                        return;
                    }
                    TalkStore.Room room = found.get();
                    if (!mayRename(room, player.getUniqueId())) {
                        social.send(player, "social.talk.rename_owner_only");
                        return;
                    }
                    String now = room.name();
                    social.api()
                            .dialogs()
                            .input(
                                    player,
                                    msg.get("social.talk.rename_title"),
                                    List.of(),
                                    msg.get("social.talk.rename_label"),
                                    now == null ? "" : now,
                                    TITLE_MAX,
                                    false,
                                    msg.get("social.ok"),
                                    msg.get("social.cancel"),
                                    text -> {
                                        String name = ProfileMenu.clean(text, TITLE_MAX);
                                        if (name.isEmpty() || name.equals(now)) {
                                            openRoom(player, roomId);
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.rename(roomId, name),
                                                v -> {
                                                    notice(
                                                            room,
                                                            plain(
                                                                    "social.talk.renamed",
                                                                    Social.name(player.getName()),
                                                                    Social.text("title", name)));
                                                    openRoom(player, roomId);
                                                });
                                    });
                });
    }

    /** Asks for a title and makes an open chat room owned by the player. */
    public void createOpen(Player player) {
        MessageService msg = social.api().messages();
        int ownMax = social.balance().openOwnMax();
        social.then(
                player,
                store.ownedOpen(player.getUniqueId()),
                owned -> {
                    if (owned >= ownMax) {
                        social.send(
                                player, "social.talk.open_own_full", Social.text("max", ownMax));
                        return;
                    }
                    social.api()
                            .dialogs()
                            .input(
                                    player,
                                    msg.get("social.talk.open_make_title"),
                                    List.of(msg.get("social.talk.open_make_body")),
                                    msg.get("social.talk.rename_label"),
                                    "",
                                    TITLE_MAX,
                                    false,
                                    msg.get("social.talk.open_make_ok"),
                                    msg.get("social.cancel"),
                                    text -> {
                                        String name = ProfileMenu.clean(text, TITLE_MAX);
                                        if (name.isEmpty()) {
                                            social.send(player, "social.talk.open_need_title");
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.open(name, player.getUniqueId()),
                                                room -> openRoom(player, room));
                                    });
                });
    }

    /** Joins an open chat room (if not in it yet) and shows it. */
    public void joinOpen(Player player, long roomId) {
        UUID self = player.getUniqueId();
        social.then(
                player,
                store.joinOpen(roomId, self, social.balance().openMax()),
                result -> {
                    switch (result) {
                        case GONE -> social.send(player, "social.talk.no_room");
                        case FULL ->
                                social.send(
                                        player,
                                        "social.talk.open_full",
                                        Social.text("max", social.balance().openMax()));
                        case ALREADY -> openRoom(player, roomId);
                        case JOINED ->
                                social.then(
                                        player,
                                        store.room(roomId, self),
                                        room -> {
                                            room.ifPresent(
                                                    r ->
                                                            notice(
                                                                    r,
                                                                    plain(
                                                                            "social.talk.joined",
                                                                            Social.name(
                                                                                    player
                                                                                            .getName()))));
                                            openRoom(player, roomId);
                                        });
                    }
                });
    }

    // ------------------------------------------------------------------ bus

    public void onPosted(SocialBus.Posted event) {
        UUID sender = event.sender().equals("null") ? null : UUID.fromString(event.sender());
        TalkStore.Msg m =
                new TalkStore.Msg(
                        event.id(),
                        sender,
                        event.senderName(),
                        event.kind(),
                        event.body(),
                        java.time.Instant.now());
        for (String s : event.members()) {
            UUID member = UUID.fromString(s);
            Player p = Bukkit.getPlayer(member);
            if (p == null) {
                continue;
            }
            TalkScreen screen = viewing.get(member);
            if (screen != null && screen.roomId() == event.room() && screen.showing(p)) {
                screen.append(m);
                if (!member.equals(sender)) {
                    markRead(p, screen);
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 0.4f, 1.8f);
                }
                screen.redraw(p);
                continue;
            }
            if (!member.equals(sender)) {
                notify(p, event);
            }
        }
    }

    private void notify(Player p, SocialBus.Posted event) {
        String preview =
                event.body().length() > 24 ? event.body().substring(0, 24) + "…" : event.body();
        social.api()
                .ui()
                .actionBar(
                        p,
                        social.api()
                                .messages()
                                .get(
                                        event.senderName().isEmpty()
                                                ? "social.talk.notify_notice"
                                                : "social.talk.notify",
                                        Social.name(event.senderName()),
                                        Social.text("text", preview)));
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.6f);
    }

    public void onRead(SocialBus.Read event) {
        UUID reader = UUID.fromString(event.reader());
        for (String s : event.members()) {
            UUID member = UUID.fromString(s);
            if (member.equals(reader)) {
                continue;
            }
            Player p = Bukkit.getPlayer(member);
            TalkScreen screen = viewing.get(member);
            if (p != null
                    && screen != null
                    && screen.roomId() == event.room()
                    && screen.showing(p)) {
                screen.read(reader, event.upTo());
                screen.redraw(p);
            }
        }
    }

    /** On join: tell about unread messages. */
    public void greet(Player player) {
        social.then(
                player,
                store.unreadTotal(player.getUniqueId()),
                n -> {
                    if (n > 0) {
                        social.send(player, "social.talk.unread_on_join", Social.text("count", n));
                    }
                });
    }

    public void quit(UUID player) {
        viewing.remove(player);
        chatBox.remove(player);
    }
}
