package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.friend.FriendStore;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * The room list of Sora Talk (/톡, /소라톡, the Sora Talk shell): rooms newest first, each with its
 * last message and the unread count as the icon's stack size. Clicking a room switches it on (shown
 * at the bottom right of the screen), right clicking opens the full room screen, shift clicking
 * leaves it (clears a 1:1 room's history). Buttons for a new chat with a friend, a group room, open
 * chat, the bottle letter, switching Sora Talk off and the shell. Open chat has its own list of
 * every open room (join by clicking, make one with a title). Main thread.
 */
public final class TalkListMenu {

    private static final int PER_PAGE = 36;

    private final TalkService talk;
    private final BottleOpener bottleOpener;

    public TalkListMenu(TalkService talk, BottleOpener bottle) {
        this.talk = talk;
        this.bottleOpener = bottle;
    }

    /** Opens the bottle letter screen of a player. */
    @FunctionalInterface
    public interface BottleOpener {
        void open(Player player);
    }

    public void open(Player player) {
        Social social = talk.social();
        social.then(
                player, talk.store().rooms(player.getUniqueId()), rooms -> show(player, rooms, 0));
    }

    private void show(Player player, List<TalkStore.Room> rooms, int page) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        int pages = Math.max(1, (rooms.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg.get(
                                "social.talk.list_title",
                                Social.text("page", shown + 1),
                                Social.text("pages", pages)),
                        6);
        menu.onBack(() -> open(player));
        UUID self = player.getUniqueId();
        TalkStore.Room on = talk.liveRoom(player);
        if (rooms.isEmpty()) {
            menu.button(
                    22,
                    Icons.of(
                            Material.NAUTILUS_SHELL,
                            msg.get("social.talk.list_empty"),
                            List.of(msg.get("social.talk.list_empty_tip"))),
                    null);
        }
        for (int i = 0; i < PER_PAGE && shown * PER_PAGE + i < rooms.size(); i++) {
            TalkStore.Room room = rooms.get(shown * PER_PAGE + i);
            boolean isOn = on != null && on.id() == room.id();
            ItemStack icon =
                    icon(
                            msg,
                            room,
                            self,
                            msg.get(isOn ? "social.talk.room_on" : "social.talk.room_click"));
            if (isOn) {
                icon.setData(
                        io.papermc.paper.datacomponent.DataComponentTypes
                                .ENCHANTMENT_GLINT_OVERRIDE,
                        true);
            }
            menu.button(
                    i,
                    icon,
                    e -> {
                        if (e.isShiftClick()) {
                            talk.rooms()
                                    .leave(
                                            player,
                                            room.id(),
                                            () -> open(player),
                                            () -> open(player));
                        } else if (e.isRightClick()) {
                            talk.openScreen(player, room.id());
                        } else {
                            talk.openRoom(player, room.id());
                        }
                    });
        }
        menu.button(
                45,
                Icons.of(
                        Material.EMERALD,
                        msg.get("social.talk.btn_new"),
                        List.of(msg.get("social.talk.btn_new_tip"))),
                e -> pickFriends(player, false));
        menu.button(
                46,
                Icons.of(
                        Material.BOOKSHELF,
                        msg.get("social.talk.btn_group"),
                        List.of(msg.get("social.talk.btn_group_tip"))),
                e -> pickFriends(player, true));
        menu.button(
                47,
                Icons.of(
                        Material.GLASS_BOTTLE,
                        msg.get("social.bottle.button"),
                        List.of(msg.get("social.bottle.button_tip"))),
                e -> bottleOpener.open(player));
        if (shown > 0) {
            menu.button(
                    48,
                    Icons.of(Material.ARROW, msg.get("social.prev"), List.of()),
                    e -> show(player, rooms, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    50,
                    Icons.of(Material.ARROW, msg.get("social.next"), List.of()),
                    e -> show(player, rooms, shown + 1));
        }
        menu.button(
                49,
                Icons.of(
                        Material.NAUTILUS_SHELL,
                        msg.get("social.talk.btn_open"),
                        List.of(msg.get("social.talk.btn_open_tip"))),
                e -> openChats(player));
        if (on != null) {
            menu.button(
                    51,
                    Icons.of(
                            Material.BARRIER,
                            msg.get("social.talk.btn_off"),
                            List.of(msg.get("social.talk.btn_off_tip"))),
                    e -> {
                        talk.off(player);
                        player.closeInventory();
                    });
        } else {
            menu.button(
                    51,
                    Icons.of(
                            Material.GRAY_DYE,
                            msg.get("social.talk.btn_is_off"),
                            List.of(msg.get("social.talk.btn_is_off_tip"))),
                    null);
        }
        menu.button(
                52,
                Icons.of(
                        Material.NAUTILUS_SHELL,
                        msg.get("social.talk.btn_shell"),
                        List.of(msg.get("social.talk.btn_shell_tip"))),
                e -> talk.giveShell(player));
        menu.button(
                53,
                Icons.of(Material.PLAYER_HEAD, msg.get("social.talk.btn_friends"), List.of()),
                e -> player.performCommand("친구"));
        menu.open(player);
    }

    private static ItemStack icon(
            MessageService msg, TalkStore.Room room, UUID self, Component click) {
        List<TalkStore.Member> others = room.others(self);
        Component title;
        UUID face = null;
        if (TalkStore.named(room.kind())) {
            String name = room.name();
            title =
                    msg.get(
                            room.kind().equals(TalkStore.OPEN)
                                    ? "social.talk.room_open"
                                    : "social.talk.room_group",
                            Social.name(name == null ? "" : name),
                            Social.text("count", room.members().size()));
        } else if (others.isEmpty()) {
            title = msg.get("social.talk.room_empty");
        } else {
            face = others.getFirst().uuid();
            title =
                    msg.get(
                            room.kind().equals(TalkStore.BOTTLE)
                                    ? "social.talk.room_bottle"
                                    : "social.talk.room_dm",
                            Social.name(others.getFirst().name()));
        }
        List<Component> lore = new ArrayList<>();
        TalkStore.Msg last = room.last();
        if (last == null) {
            lore.add(msg.get("social.talk.room_no_message"));
        } else {
            String body =
                    last.body().length() > 30 ? last.body().substring(0, 30) + "…" : last.body();
            lore.add(
                    msg.get(
                            last.sender() == null
                                    ? "social.talk.room_last_notice"
                                    : "social.talk.room_last",
                            Social.name(last.senderName()),
                            Social.text("text", body)));
            lore.add(
                    msg.get(
                            "social.talk.room_time",
                            Placeholder.component("ago", Icons.ago(msg, last.at()))));
        }
        if (room.unread() > 0) {
            lore.add(msg.get("social.talk.room_unread", Social.text("count", room.unread())));
        }
        lore.add(click);
        lore.add(
                msg.get(
                        TalkStore.named(room.kind())
                                ? "social.talk.room_leave_hint"
                                : "social.talk.room_clear_hint"));
        ItemStack stack =
                face != null
                        ? Icons.head(face, title, lore)
                        : Icons.of(
                                switch (room.kind()) {
                                    case TalkStore.GROUP -> Material.BOOKSHELF;
                                    case TalkStore.OPEN -> Material.NAUTILUS_SHELL;
                                    default -> Material.PAPER;
                                },
                                title,
                                lore);
        return Icons.counted(stack, room.unread());
    }

    // ------------------------------------------------------------------ open chat

    /** Open chat rooms loaded for the list (five pages). */
    private static final int OPEN_LOAD = 45 * 5;

    /** The list of every open chat room (/톡 오픈). */
    public void openChats(Player player) {
        Social social = talk.social();
        social.then(player, talk.store().openRooms(OPEN_LOAD), rooms -> showOpen(player, rooms, 0));
    }

    private void showOpen(Player player, List<TalkStore.OpenRoom> rooms, int page) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        int per = 45;
        int pages = Math.max(1, (rooms.size() + per - 1) / per);
        int shown = Math.clamp(page, 0, pages - 1);
        int max = social.balance().openMax();
        Menu menu =
                new Menu(
                        msg.get(
                                "social.talk.open_list_title",
                                Social.text("page", shown + 1),
                                Social.text("pages", pages)),
                        6);
        menu.onBack(() -> openChats(player));
        if (rooms.isEmpty()) {
            menu.button(
                    22,
                    Icons.of(
                            Material.NAUTILUS_SHELL,
                            msg.get("social.talk.open_empty"),
                            List.of(msg.get("social.talk.open_empty_tip"))),
                    null);
        }
        for (int i = 0; i < per && shown * per + i < rooms.size(); i++) {
            TalkStore.OpenRoom room = rooms.get(shown * per + i);
            List<Component> lore = new ArrayList<>();
            String owner = room.ownerName();
            if (owner != null) {
                lore.add(msg.get("social.talk.open_owner", Social.name(owner)));
            }
            lore.add(
                    msg.get(
                            "social.talk.open_members",
                            Social.text("count", room.members()),
                            Social.text("max", max)));
            java.time.Instant last = room.last();
            lore.add(
                    last == null
                            ? msg.get("social.talk.room_no_message")
                            : msg.get(
                                    "social.talk.open_last",
                                    Placeholder.component("ago", Icons.ago(msg, last))));
            lore.add(
                    msg.get(
                            room.members() >= max
                                    ? "social.talk.open_click_full"
                                    : "social.talk.open_click"));
            menu.button(
                    i,
                    Icons.of(
                            Material.NAUTILUS_SHELL,
                            msg.get("social.talk.open_name", Social.name(room.name())),
                            lore),
                    e -> talk.joinOpen(player, room.id()));
        }
        menu.button(
                45,
                Icons.of(Material.ARROW, msg.get("social.talk.btn_list"), List.of()),
                e -> open(player));
        if (shown > 0) {
            menu.button(
                    48,
                    Icons.of(Material.ARROW, msg.get("social.prev"), List.of()),
                    e -> showOpen(player, rooms, shown - 1));
        }
        menu.button(
                49,
                Icons.of(
                        Material.LIME_DYE,
                        msg.get("social.talk.open_make"),
                        List.of(msg.get("social.talk.open_make_tip"))),
                e -> talk.createOpen(player));
        if (shown < pages - 1) {
            menu.button(
                    50,
                    Icons.of(Material.ARROW, msg.get("social.next"), List.of()),
                    e -> showOpen(player, rooms, shown + 1));
        }
        menu.open(player);
    }

    // ------------------------------------------------------------------ new chats

    /** Friend picker: one friend opens a 1:1 room; for a group, pick several then make it. */
    private void pickFriends(Player player, boolean group) {
        Social social = talk.social();
        social.then(
                player,
                talk.friends().store().friends(player.getUniqueId()),
                list -> {
                    if (list.isEmpty()) {
                        social.send(player, "social.talk.no_friends");
                        return;
                    }
                    showPicker(player, list, group, new LinkedHashSet<>());
                });
    }

    private void showPicker(
            Player player, List<FriendStore.Friend> list, boolean group, Set<UUID> picked) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        int max = social.balance().groupMax();
        Menu menu =
                new Menu(
                        msg.get(group ? "social.talk.pick_group_title" : "social.talk.pick_title"),
                        6);
        for (int i = 0; i < 45 && i < list.size(); i++) {
            FriendStore.Friend f = list.get(i);
            boolean on = picked.contains(f.uuid());
            List<Component> lore =
                    group
                            ? List.of(msg.get(on ? "social.talk.picked" : "social.talk.not_picked"))
                            : List.of();
            ItemStack head =
                    Icons.head(
                            f.uuid(),
                            msg.get("social.talk.pick_name", Social.name(f.name())),
                            lore);
            if (on) {
                head.setData(
                        io.papermc.paper.datacomponent.DataComponentTypes
                                .ENCHANTMENT_GLINT_OVERRIDE,
                        true);
            }
            menu.button(
                    i,
                    head,
                    e -> {
                        if (!group) {
                            talk.openDm(
                                    player,
                                    new wiki.creeper.harbor.common.model.PlayerRef(
                                            f.uuid(), f.name()));
                            return;
                        }
                        if (on) {
                            picked.remove(f.uuid());
                        } else if (picked.size() + 1 < max) {
                            picked.add(f.uuid());
                        } else {
                            social.send(player, "social.talk.group_full", Social.text("max", max));
                        }
                        showPicker(player, list, true, picked);
                    });
        }
        if (group) {
            menu.button(
                    49,
                    Icons.of(
                            Material.LIME_DYE,
                            msg.get("social.talk.make_group", Social.text("count", picked.size())),
                            List.of(msg.get("social.talk.make_group_tip"))),
                    e -> makeGroup(player, picked));
        }
        menu.open(player);
    }

    private void makeGroup(Player player, Set<UUID> picked) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        if (picked.size() < 2) {
            social.send(player, "social.talk.group_too_small");
            return;
        }
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.group_name_title"),
                        List.of(),
                        msg.get("social.talk.group_name_label"),
                        "",
                        TalkService.TITLE_MAX,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        name -> {
                            String clean = ProfileMenu.clean(name, TalkService.TITLE_MAX);
                            List<UUID> members = new ArrayList<>();
                            members.add(player.getUniqueId());
                            members.addAll(picked);
                            social.then(
                                    player,
                                    talk.store()
                                            .group(
                                                    clean.isEmpty() ? player.getName() : clean,
                                                    members),
                                    room -> talk.openRoom(player, room));
                        });
    }
}
