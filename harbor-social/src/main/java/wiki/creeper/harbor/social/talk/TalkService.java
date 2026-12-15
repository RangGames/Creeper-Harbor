package wiki.creeper.harbor.social.talk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Sora Talk: opening rooms, sending, and delivering messages and read receipts to whichever server
 * the members are on. Opening a room switches it on ({@link TalkLive}): it shows at the left of the
 * screen while the player plays and their chat lines go to it; the full room screen ({@link
 * TalkScreen}) is still there from the Sora Talk menu. A member who has the room on or open sees
 * the message appear (and reads it at once); others get a short notice above the hotbar and a
 * sound. Main thread.
 */
public final class TalkService {

    /** Messages loaded per page of a room. */
    static final int PAGE = 30;

    /** Characters of a room title (social_room.name). */
    public static final int TITLE_MAX = 24;

    private final Social social;
    private final TalkStore store;
    private final Presence presence;
    private final FriendService friends;
    private final Map<UUID, TalkScreen> viewing = new HashMap<>();
    private final TalkLive live;
    private final TalkStatus status;
    private final TalkRooms rooms;
    private final TalkScreens screens;

    /** Players away from the keyboard who got messages on their panel they have not read yet. */
    private final Set<UUID> unseen = new java.util.HashSet<>();

    private final TalkOpenMenu openMenu;

    /** Players whose next chat line goes to the public chat although a room is on (any thread). */
    private final Set<UUID> publicLine = ConcurrentHashMap.newKeySet();

    /** Opens the Sora Talk menu (the room list). */
    private java.util.function.Consumer<Player> menu = p -> {};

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
        this.live = new TalkLive(social.api().redis());
        this.status = new TalkStatus(social, presence, live, viewing);
        this.rooms = new TalkRooms(this);
        this.screens = new TalkScreens(this);
        this.openMenu = new TalkOpenMenu(this);
    }

    TalkOpenMenu openMenu() {
        return openMenu;
    }

    /** The open chat settings of a room the player is in. */
    public void openSettings(Player player, long roomId) {
        openMenu.open(player, roomId);
    }

    /** /톡 설정: settings of the open chat room that is on. */
    public void settingsLive(Player player) {
        TalkStore.Room on = live.room(player.getUniqueId());
        if (on == null || !on.kind().equals(TalkStore.OPEN)) {
            social.send(player, "social.talk.settings_none");
            return;
        }
        openMenu.open(player, on.id());
    }

    /** /톡 참여 번호: joins an open chat room by its number (private rooms too). */
    public void joinNumber(Player player, long roomId) {
        rooms.joinOpen(player, roomId);
    }

    /** Sets what opens the Sora Talk menu (after the room list exists). */
    public void menu(java.util.function.Consumer<Player> opener) {
        this.menu = opener;
    }

    private java.util.function.Consumer<Player> onSent = p -> {};

    /** Runs after a player sent a message (today's fortune mission). */
    public void onSent(java.util.function.Consumer<Player> hook) {
        this.onSent = hook;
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

    Presence presence() {
        return presence;
    }

    Map<UUID, TalkScreen> viewing() {
        return viewing;
    }

    ProfileOpener profileOpener() {
        return profiles;
    }

    TalkRooms rooms() {
        return rooms;
    }

    /** Asks for a message (Dialog input) and sends it, then shows the room screen again. */
    public void write(Player player, long roomId) {
        screens.write(player, roomId);
    }

    // ------------------------------------------------------------------ opening

    /** Opens (making it if needed) the 1:1 room with someone and switches it on. */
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

    /**
     * Switches a room the player is in on (shown at the bottom right of the screen, chat goes to
     * it).
     */
    public void openRoom(Player player, long roomId) {
        load(
                player,
                roomId,
                false,
                (room, header, messages, more) -> liveOn(player, room, header, messages, false));
    }

    /** Opens the full room screen of a room the player is in, at the newest message. */
    public void openScreen(Player player, long roomId) {
        load(
                player,
                roomId,
                false,
                (room, header, messages, more) ->
                        screens.show(player, room, header, messages, more));
    }

    @FunctionalInterface
    private interface Opened {
        void open(
                TalkStore.Room room, Component header, List<TalkStore.Msg> messages, boolean more);
    }

    /** Loads a room with its newest messages and header; quiet: no message if it is gone. */
    private void load(Player player, long roomId, boolean quiet, Opened then) {
        UUID self = player.getUniqueId();
        CompletableFuture<Optional<TalkStore.Room>> room = store.room(roomId, self);
        CompletableFuture<List<TalkStore.Msg>> messages =
                store.messages(roomId, self, Long.MAX_VALUE, PAGE + 1);
        social.then(
                player,
                room.thenCombine(messages, Loaded::new),
                loaded -> {
                    Optional<TalkStore.Room> r = loaded.room();
                    List<TalkStore.Msg> m = loaded.messages();
                    if (r.isEmpty()) {
                        if (!quiet) {
                            social.send(player, "social.talk.no_room");
                        }
                        return;
                    }
                    boolean more = m.size() > PAGE;
                    List<TalkStore.Msg> shown = more ? m.subList(1, m.size()) : m;
                    status.headerThen(
                            player, r.get(), header -> then.open(r.get(), header, shown, more));
                });
    }

    void markRead(Player player, TalkStore.Room room, long upTo) {
        if (upTo <= 0) {
            return;
        }
        unseen.remove(player.getUniqueId());
        String reader = player.getUniqueId() + "";
        // The receipt goes to the members as the database has them now: the room the player has
        // on may predate someone who joined since, whose "1" would then never go away
        var _ =
                store.markRead(room.id(), player.getUniqueId(), upTo)
                        .thenCompose(v -> store.members(room.id()))
                        .thenAccept(
                                members ->
                                        social.api()
                                                .bus()
                                                .publish(
                                                        SocialBus.READ,
                                                        new SocialBus.Read(
                                                                room.id(),
                                                                reader,
                                                                upTo,
                                                                members.stream()
                                                                        .map(m -> m.uuid() + "")
                                                                        .toList())));
    }

    // ------------------------------------------------------------------ sending

    /**
     * A chat line from {@code player} (any thread): true if it went to the room that is on, so the
     * caller drops it from the public chat. A line starting with {@code #} goes to the public chat
     * (without the mark), as does every line while no room is on.
     */
    public boolean chatLine(Player player, String text) {
        UUID self = player.getUniqueId();
        if (publicLine.remove(self)) {
            return false;
        }
        Long room = live.chatRoom(self);
        if (room == null) {
            return false;
        }
        if (text.startsWith("#")) {
            String rest = text.substring(1).strip();
            social.main()
                    .execute(
                            () -> {
                                if (player.isOnline() && !rest.isEmpty()) {
                                    publicLine.add(self);
                                    player.chat(rest);
                                    publicLine.remove(self);
                                }
                            });
            return true;
        }
        String body = ProfileMenu.clean(text, social.balance().talkMax());
        social.main()
                .execute(
                        () -> {
                            if (player.isOnline() && !body.isEmpty()) {
                                send(player, room, body, () -> {});
                            }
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
                        left(player, roomId);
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
                                            onSent.accept(player);
                                            after.run();
                                        });
                            });
                });
    }

    private void publish(TalkStore.Room room, TalkStore.Msg m) {
        publish(room.id(), room.members().stream().map(TalkStore.Member::uuid).toList(), m);
    }

    private void publish(long roomId, List<UUID> members, TalkStore.Msg m) {
        social.api()
                .bus()
                .publish(
                        SocialBus.POSTED,
                        new SocialBus.Posted(
                                roomId,
                                m.id(),
                                String.valueOf(m.sender()),
                                m.senderName(),
                                m.kind(),
                                m.body(),
                                members.stream().map(x -> x + "").toList()));
    }

    /** Posts a notice line to a room (a member left, a room was made), to its members now. */
    void notice(TalkStore.Room room, String body) {
        notice(room.id(), body);
    }

    void notice(long roomId, String body) {
        var _ =
                store.post(roomId, null, TalkStore.SYSTEM, body)
                        .thenCombine(store.members(roomId), (m, members) -> Map.entry(m, members))
                        .thenAcceptAsync(
                                e ->
                                        publish(
                                                roomId,
                                                e.getValue().stream().map(x -> x.uuid()).toList(),
                                                e.getKey()),
                                social.main());
    }

    /**
     * Tells every server the room changed (members, owner, roles, title, settings), so panels and
     * screens showing it reload it. {@code extra}: someone no longer a member who must hear it.
     */
    void roomChanged(long roomId, @org.jspecify.annotations.Nullable UUID kicked) {
        var _ =
                store.members(roomId)
                        .thenAccept(
                                members -> {
                                    List<String> to =
                                            new java.util.ArrayList<>(
                                                    members.stream()
                                                            .map(m -> m.uuid() + "")
                                                            .toList());
                                    if (kicked != null) {
                                        to.add(kicked + "");
                                    }
                                    social.api()
                                            .bus()
                                            .publish(
                                                    SocialBus.ROOM,
                                                    new SocialBus.RoomChanged(
                                                            roomId,
                                                            to,
                                                            kicked == null ? "" : kicked + ""));
                                });
    }

    /** A room changed somewhere: reload it for the members here who have it on or open. */
    public void onRoomChanged(SocialBus.RoomChanged event) {
        for (String s : event.members()) {
            UUID member = UUID.fromString(s);
            Player p = Bukkit.getPlayer(member);
            if (p == null) {
                continue;
            }
            if (s.equals(event.kicked())) {
                left(p, event.room());
                social.send(p, "social.talk.kicked_you");
                continue;
            }
            TalkStore.Room on = live.room(member);
            TalkScreen screen = viewing.get(member);
            boolean onHere = on != null && on.id() == event.room();
            boolean openHere =
                    screen != null && screen.roomId() == event.room() && screen.showing(p);
            if (!onHere && !openHere) {
                continue;
            }
            social.then(
                    p,
                    store.room(event.room(), member),
                    found -> {
                        if (found.isEmpty()) {
                            left(p, event.room());
                            return;
                        }
                        TalkStore.Room room = found.get();
                        status.headerThen(
                                p,
                                room,
                                header -> {
                                    if (live.refresh(member, room, header)) {
                                        live.redraw(p);
                                    }
                                    TalkScreen sc = viewing.get(member);
                                    if (sc != null && sc.roomId() == room.id() && sc.showing(p)) {
                                        sc.refresh(room);
                                        sc.header(header);
                                        sc.redraw(p);
                                    }
                                });
                    });
        }
    }

    /**
     * The player is back at the keyboard (status no longer away): messages that came onto their
     * panel meanwhile are read now.
     */
    public void resumed(UUID player) {
        if (!unseen.remove(player)) {
            return;
        }
        Player p = Bukkit.getPlayer(player);
        TalkStore.Room on = live.room(player);
        if (p != null && on != null) {
            markRead(p, on, live.newestId(player));
        }
    }

    /** Whether the player is away from the keyboard (has not moved for a while). */
    private boolean away(Player p) {
        return presence.status(p, social.balance().afkSeconds()).equals(Presence.AWAY);
    }

    /** Plain text of a message (notice lines are stored as plain text). */
    String plain(
            String key,
            net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        return PlainTextComponentSerializer.plainText()
                .serialize(social.api().messages().get(key, resolvers));
    }

    // ------------------------------------------------------------------ named rooms

    /** Asks for a title and makes an open chat room owned by the player. */
    public void createOpen(Player player) {
        rooms.createOpen(player);
    }

    /** Joins an open chat room (if not in it yet) and switches it on. */
    public void joinOpen(Player player, long roomId) {
        rooms.joinOpen(player, roomId);
    }

    // ------------------------------------------------------------------ switched on

    private void liveOn(
            Player player,
            TalkStore.Room room,
            Component header,
            List<TalkStore.Msg> messages,
            boolean quiet) {
        boolean wasOn = live.room(player.getUniqueId()) != null;
        if (!quiet
                && player.getOpenInventory().getTopInventory().getHolder(false)
                        instanceof wiki.creeper.harbor.core.gui.Menu) {
            player.closeInventory();
        }
        live.on(player, room, header, messages);
        markRead(player, room, live.newestId(player.getUniqueId()));
        if (!quiet && !wasOn) {
            social.send(player, "social.talk.live_on");
        }
    }

    /** The room that is on for the player, if any. */
    public TalkStore.@org.jspecify.annotations.Nullable Room liveRoom(Player player) {
        return live.room(player.getUniqueId());
    }

    /** Switches Sora Talk off (the panel goes away, chat goes to the public chat). */
    public void off(Player player) {
        if (live.room(player.getUniqueId()) == null) {
            return;
        }
        live.off(player);
        social.send(player, "social.talk.live_off");
    }

    /**
     * F: switches Sora Talk off, or back on with the room that was on last (the menu if there was
     * none).
     */
    public void toggle(Player player) {
        UUID self = player.getUniqueId();
        if (live.room(self) != null) {
            off(player);
            return;
        }
        Long last = live.last(self);
        if (last != null) {
            openRoom(player, last);
            return;
        }
        social.then(
                player,
                live.saved(self),
                saved -> {
                    if (saved.isPresent()) {
                        openRoom(player, saved.get().room());
                    } else {
                        menu.accept(player);
                    }
                });
    }

    /** /소라톡 켜기: switches Sora Talk back on (as F does), if it is off. */
    public void toggleOn(Player player) {
        if (live.room(player.getUniqueId()) != null) {
            social.send(player, "social.talk.live_already");
            return;
        }
        toggle(player);
    }

    /** On join: switches the room back on if it was on (on another server too). */
    public void restore(Player player) {
        UUID self = player.getUniqueId();
        social.then(
                player,
                live.saved(self),
                saved ->
                        saved.ifPresent(
                                s -> {
                                    live.remember(self, s.room());
                                    if (s.on()) {
                                        load(
                                                player,
                                                s.room(),
                                                true,
                                                (room, header, messages, more) ->
                                                        liveOn(
                                                                player, room, header, messages,
                                                                true));
                                    }
                                }));
    }

    /** /톡 나가기: leaves the room that is on (clears it if it is a 1:1 room). */
    public void leaveLive(Player player) {
        TalkStore.Room on = live.room(player.getUniqueId());
        if (on == null) {
            social.send(player, "social.talk.leave_none");
            return;
        }
        rooms.leave(player, on.id(), () -> {}, () -> {});
    }

    /** The player left a room (or cleared or lost it): switch it off if it was on. */
    void left(Player player, long roomId) {
        UUID self = player.getUniqueId();
        TalkStore.Room on = live.room(self);
        if (on != null && on.id() == roomId) {
            live.off(player);
        }
        TalkScreen screen = viewing.get(self);
        if (screen != null && screen.roomId() == roomId && screen.showing(player)) {
            player.closeInventory();
        }
    }

    /** Gives the Sora Talk shell if the player has none. */
    public void giveShell(Player player) {
        if (TalkShell.has(player)) {
            social.send(player, "social.talk.shell_have");
            return;
        }
        var rest = player.getInventory().addItem(TalkShell.create(social.api().messages()));
        if (!rest.isEmpty()) {
            social.send(player, "social.talk.shell_full");
            return;
        }
        social.send(player, "social.talk.shell_given");
    }

    /** Opens the Sora Talk menu. */
    public void openMenu(Player player) {
        menu.accept(player);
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
            TalkStore.Room seen = null;
            boolean looking = false;
            TalkScreen screen = viewing.get(member);
            if (screen != null && screen.roomId() == event.room() && screen.showing(p)) {
                screen.append(m);
                screen.redraw(p);
                seen = screen.room();
                looking = true;
            }
            if (live.append(member, event.room(), m)) {
                live.redraw(p);
                if (seen == null) {
                    seen = live.room(member);
                }
            }
            if (seen != null) {
                if (!member.equals(sender)) {
                    // The panel being on is not reading it: someone away from the keyboard reads
                    // it when they are back (resumed); the full screen open counts as reading
                    if (looking || !away(p)) {
                        markRead(p, seen, m.id());
                    } else {
                        unseen.add(member);
                    }
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 0.4f, 1.8f);
                }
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

    /** A player's status changed on some server: 1:1 room headers showing them follow. */
    public void onStatus(SocialBus.Status event) {
        status.onStatus(event);
    }

    public void onRead(SocialBus.Read event) {
        UUID reader = UUID.fromString(event.reader());
        for (String s : event.members()) {
            UUID member = UUID.fromString(s);
            if (member.equals(reader)) {
                continue;
            }
            Player p = Bukkit.getPlayer(member);
            if (p == null) {
                continue;
            }
            TalkScreen screen = viewing.get(member);
            if (screen != null && screen.roomId() == event.room() && screen.showing(p)) {
                screen.read(reader, event.upTo());
                screen.redraw(p);
            }
            if (live.read(member, event.room(), reader, event.upTo())) {
                live.redraw(p);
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
        unseen.remove(player);
        publicLine.remove(player);
        live.quit(player);
    }

    /** Plugin disable: takes the panels away. */
    public void stop() {
        live.stop();
    }
}
