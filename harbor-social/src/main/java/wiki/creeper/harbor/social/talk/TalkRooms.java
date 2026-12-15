package wiki.creeper.harbor.social.talk;

import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Sora Talk room changes: leaving a room (clearing a 1:1 room's history), renaming group and open
 * chat rooms, making and joining open chat rooms (with a password if it has one). Every change of
 * members, owner or title is told to all servers ({@link TalkService#roomChanged}). Main thread.
 */
final class TalkRooms {

    /** Characters of an open chat password. */
    static final int PASSWORD_MAX = 16;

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
                    boolean alone = room.members().size() <= 1;
                    String body =
                            !open
                                    ? "social.talk.leave_body"
                                    : alone
                                            ? "social.talk.leave_body_last"
                                            : owner
                                                    ? "social.talk.leave_body_owner_next"
                                                    : "social.talk.leave_body_open";
                    social.api()
                            .dialogs()
                            .confirm(
                                    player,
                                    msg.get("social.talk.leave_title"),
                                    List.of(msg.get(body)),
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
                                                result -> left(player, room, open, result, done));
                                    });
                });
    }

    private void left(
            Player player,
            TalkStore.Room room,
            boolean open,
            TalkStore.Left result,
            Runnable done) {
        talk.left(player, room.id());
        if (!result.closed()) {
            talk.notice(room.id(), talk.plain("social.talk.left", Social.name(player.getName())));
            TalkStore.Member next = result.newOwner();
            if (next != null) {
                talk.notice(
                        room.id(),
                        talk.plain(
                                "social.talk.owner_left",
                                Social.name(player.getName()),
                                Social.text("next", next.name())));
            }
            talk.roomChanged(room.id(), null);
        }
        social.send(
                player,
                result.closed()
                        ? "social.talk.left_closed"
                        : open ? "social.talk.left_open" : "social.talk.left_done");
        done.run();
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

    /** Group rooms: any member renames; open chat: the owner and sub-owners. */
    static boolean mayRename(TalkStore.Room room, UUID self) {
        return room.kind().equals(TalkStore.GROUP)
                || (room.kind().equals(TalkStore.OPEN) && room.staff(self));
    }

    /** Asks for a new room title (Dialog input), renames, posts a notice, then {@code after}. */
    void rename(Player player, long roomId, Runnable after) {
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
                        social.send(player, "social.talk.rename_staff_only");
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
                                            after.run();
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
                                                    talk.roomChanged(roomId, null);
                                                    after.run();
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
        join(player, roomId, null);
    }

    private void join(Player player, long roomId, @org.jspecify.annotations.Nullable String pw) {
        UUID self = player.getUniqueId();
        int max = social.balance().openMax();
        social.then(
                player,
                store.joinOpen(roomId, self, max, pw, false),
                result -> {
                    switch (result) {
                        case GONE -> social.send(player, "social.talk.no_room");
                        case FULL -> social.send(player, "social.talk.open_full_now");
                        case BANNED -> social.send(player, "social.talk.open_banned");
                        case PASSWORD -> askPassword(player, roomId, false);
                        case WRONG_PASSWORD -> askPassword(player, roomId, true);
                        case ALREADY -> talk.openRoom(player, roomId);
                        case JOINED -> joined(player, roomId);
                    }
                });
    }

    private void askPassword(Player player, long roomId, boolean wrong) {
        MessageService msg = social.api().messages();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.password_title"),
                        List.of(
                                msg.get(
                                        wrong
                                                ? "social.talk.password_wrong"
                                                : "social.talk.password_body")),
                        msg.get("social.talk.password_label"),
                        "",
                        PASSWORD_MAX,
                        false,
                        msg.get("social.talk.password_ok"),
                        msg.get("social.cancel"),
                        text -> {
                            String pw = text.strip();
                            if (pw.isEmpty()) {
                                return;
                            }
                            join(player, roomId, pw);
                        });
    }

    /** A member brings a friend into an open chat room (no password asked). */
    void invite(Player player, long roomId, wiki.creeper.harbor.common.model.PlayerRef friend) {
        social.then(
                player,
                store.joinOpen(roomId, friend.uuid(), social.balance().openMax(), null, true),
                result -> {
                    switch (result) {
                        case JOINED -> {
                            social.send(
                                    player, "social.talk.invited_done", Social.name(friend.name()));
                            talk.notice(
                                    roomId,
                                    talk.plain(
                                            "social.talk.invited",
                                            Social.name(player.getName()),
                                            Social.text("target", friend.name())));
                            talk.roomChanged(roomId, null);
                        }
                        case ALREADY ->
                                social.send(
                                        player,
                                        "social.talk.invite_already",
                                        Social.name(friend.name()));
                        case BANNED ->
                                social.send(
                                        player,
                                        "social.talk.invite_banned",
                                        Social.name(friend.name()));
                        case FULL -> social.send(player, "social.talk.open_full_now");
                        default -> social.send(player, "social.talk.no_room");
                    }
                });
    }

    /** After the player came in: a notice for all, the new head count, the room on for them. */
    private void joined(Player player, long roomId) {
        talk.notice(roomId, talk.plain("social.talk.joined", Social.name(player.getName())));
        talk.roomChanged(roomId, null);
        talk.openRoom(player, roomId);
    }
}
