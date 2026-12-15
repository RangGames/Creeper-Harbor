package wiki.creeper.harbor.social.talk;

import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Sora Talk room changes: leaving a room (clearing a 1:1 room's history), renaming group and open
 * chat rooms, making and joining open chat rooms. Main thread.
 */
final class TalkRooms {

    private final TalkService talk;
    private final Social social;
    private final TalkStore store;

    TalkRooms(TalkService talk) {
        this.talk = talk;
        this.social = talk.social();
        this.store = talk.store();
    }

    /**
     * Leaves a group or open chat room, or clears a 1:1 room's history for the player only (the
     * room comes back with the next message). Asks first.
     *
     * @param cancel runs when the player says no
     * @param done runs after the room was left or cleared
     */
    void leave(Player player, long roomId, Runnable cancel, Runnable done) {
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
                    if (!TalkStore.named(room.kind())) {
                        clear(player, room, cancel, done);
                        return;
                    }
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
                                            cancel.run();
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.leaveRoom(roomId, player.getUniqueId()),
                                                next -> {
                                                    talk.left(player, roomId);
                                                    talk.notice(
                                                            room,
                                                            talk.plain(
                                                                    "social.talk.left",
                                                                    Social.name(player.getName())));
                                                    next.ifPresent(
                                                            m ->
                                                                    talk.notice(
                                                                            room,
                                                                            talk.plain(
                                                                                    "social.talk.owner_changed",
                                                                                    Social.name(
                                                                                            m
                                                                                                    .name()))));
                                                    social.send(
                                                            player,
                                                            open
                                                                    ? "social.talk.left_open"
                                                                    : "social.talk.left_done");
                                                    done.run();
                                                });
                                    });
                });
    }

    /** Clears a 1:1 room's history for the player only, after asking. */
    private void clear(Player player, TalkStore.Room room, Runnable cancel, Runnable done) {
        MessageService msg = social.api().messages();
        List<TalkStore.Member> others = room.others(player.getUniqueId());
        String other = others.isEmpty() ? "" : others.getFirst().name();
        social.api()
                .dialogs()
                .confirm(
                        player,
                        msg.get("social.talk.clear_title"),
                        List.of(msg.get("social.talk.clear_body", Social.name(other))),
                        msg.get("social.yes"),
                        msg.get("social.no"),
                        yes -> {
                            if (!yes) {
                                cancel.run();
                                return;
                            }
                            social.then(
                                    player,
                                    store.clear(room.id(), player.getUniqueId()),
                                    v -> {
                                        talk.left(player, room.id());
                                        social.send(player, "social.talk.cleared");
                                        done.run();
                                    });
                        });
    }

    /** Group rooms: any member renames; open chat: only the owner. */
    static boolean mayRename(TalkStore.Room room, UUID self) {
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
                                    TalkService.TITLE_MAX,
                                    false,
                                    msg.get("social.ok"),
                                    msg.get("social.cancel"),
                                    text -> {
                                        String name =
                                                ProfileMenu.clean(text, TalkService.TITLE_MAX);
                                        if (name.isEmpty() || name.equals(now)) {
                                            talk.openScreen(player, roomId);
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.rename(roomId, name),
                                                v -> {
                                                    talk.notice(
                                                            room,
                                                            talk.plain(
                                                                    "social.talk.renamed",
                                                                    Social.name(player.getName()),
                                                                    Social.text("title", name)));
                                                    talk.openScreen(player, roomId);
                                                });
                                    });
                });
    }

    /** Asks for a title and makes an open chat room owned by the player. */
    void createOpen(Player player) {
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
                                    TalkService.TITLE_MAX,
                                    false,
                                    msg.get("social.talk.open_make_ok"),
                                    msg.get("social.cancel"),
                                    text -> {
                                        String name =
                                                ProfileMenu.clean(text, TalkService.TITLE_MAX);
                                        if (name.isEmpty()) {
                                            social.send(player, "social.talk.open_need_title");
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.open(name, player.getUniqueId()),
                                                room -> talk.openRoom(player, room));
                                    });
                });
    }

    /** Joins an open chat room (if not in it yet) and switches it on. */
    void joinOpen(Player player, long roomId) {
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
                        case ALREADY -> talk.openRoom(player, roomId);
                        case JOINED ->
                                social.then(
                                        player,
                                        store.room(roomId, self),
                                        room -> {
                                            room.ifPresent(
                                                    r ->
                                                            talk.notice(
                                                                    r,
                                                                    talk.plain(
                                                                            "social.talk.joined",
                                                                            Social.name(
                                                                                    player
                                                                                            .getName()))));
                                            talk.openRoom(player, roomId);
                                        });
                    }
                });
    }
}
