package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * leaves it (clears a 1:1 room's history), shift right clicking pins it, Q opens an open chat
 * room's settings. The player picks the sort order and what the room icons tell. Buttons for a new
 * chat with a friend, a group room, open chat, the bottle letter, switching Sora Talk off and the
 * shell. Open chat has its own list of every open room (join by clicking, make one with a title).
 * Main thread.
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

    // ------------------------------------------------------------------ list settings

    /** Room list sort orders, in the order the sort button goes through them. */
    static final List<String> SORTS = List.of("recent", "unread", "name", "kind");

    /** What the room icons tell (bits of {@link TalkStore.ListPrefs#lore}). */
    static final int LAST = 1;

    static final int TIME = 1 << 1;
    static final int UNREAD = 1 << 2;
    static final int MEMBERS = 1 << 3;
    static final int ROLE = 1 << 4;
    static final int HINTS = 1 << 5;
    static final int LONG = 1 << 6;
    static final int KIND = 1 << 7;

    /** The bits shown before the player changed anything. */
    static final int DEFAULT_LORE = LAST | TIME | UNREAD | MEMBERS | ROLE | HINTS | KIND;

    /** The toggles of the list settings screen: bit and message key, in slot order. */
    private static final List<Map.Entry<Integer, String>> TOGGLES =
            List.of(
                    Map.entry(KIND, "kind"),
                    Map.entry(LAST, "last"),
                    Map.entry(LONG, "long"),
                    Map.entry(TIME, "time"),
                    Map.entry(UNREAD, "unread"),
                    Map.entry(MEMBERS, "members"),
                    Map.entry(ROLE, "role"),
                    Map.entry(HINTS, "hints"));

    private static int lore(TalkStore.ListPrefs prefs) {
        return prefs.lore() < 0 ? DEFAULT_LORE : prefs.lore();
    }

    private static String sort(TalkStore.ListPrefs prefs) {
        return SORTS.contains(prefs.sort()) ? prefs.sort() : SORTS.getFirst();
    }

    /** Pinned rooms first, then by the player's sort order. */
    static List<TalkStore.Room> sorted(List<TalkStore.Room> rooms, String sort, UUID self) {
        Comparator<TalkStore.Room> recent =
                Comparator.comparingLong(TalkStore.Room::lastId).reversed();
        Comparator<TalkStore.Room> order =
                switch (sort) {
                    case "unread" ->
                            Comparator.comparing((TalkStore.Room r) -> r.unread() == 0)
                                    .thenComparing(recent);
                    case "name" ->
                            Comparator.comparing(
                                            (TalkStore.Room r) ->
                                                    title(r, self)
                                                            .toLowerCase(java.util.Locale.ROOT))
                                    .thenComparing(recent);
                    case "kind" ->
                            Comparator.comparingInt((TalkStore.Room r) -> kindOrder(r.kind()))
                                    .thenComparing(recent);
                    default -> recent;
                };
        List<TalkStore.Room> out = new ArrayList<>(rooms);
        out.sort(Comparator.comparing((TalkStore.Room r) -> !r.pinned()).thenComparing(order));
        return out;
    }

    private static int kindOrder(String kind) {
        return switch (kind) {
            case TalkStore.DM -> 0;
            case TalkStore.GROUP -> 1;
            case TalkStore.OPEN -> 2;
            default -> 3;
        };
    }

    /** The name a room goes by in the list (for sorting by name). */
    private static String title(TalkStore.Room room, UUID self) {
        if (TalkStore.named(room.kind())) {
            String name = room.name();
            return name == null ? "" : name;
        }
        List<TalkStore.Member> others = room.others(self);
        return others.isEmpty() ? "" : others.getFirst().name();
    }

    private void savePrefs(Player player, TalkStore.ListPrefs prefs, Runnable after) {
        talk.social()
                .then(
                        player,
                        talk.store().saveListPrefs(player.getUniqueId(), prefs),
                        v -> after.run());
    }

    /** The list settings screen: one toggle per thing the room icons can tell. */
    private void prefsMenu(Player player, TalkStore.ListPrefs prefs) {
        MessageService msg = talk.social().api().messages();
        int bits = lore(prefs);
        Menu menu = new Menu(msg.get("social.talk.lore_title"), 3);
        menu.onBack(() -> prefsMenu(player, prefs));
        for (int i = 0; i < TOGGLES.size(); i++) {
            int bit = TOGGLES.get(i).getKey();
            String key = TOGGLES.get(i).getValue();
            boolean on = (bits & bit) != 0;
            menu.button(
                    9 + i,
                    Icons.of(
                            on ? Material.LIME_DYE : Material.GRAY_DYE,
                            msg.get(
                                    "social.talk.lore_item",
                                    Placeholder.component(
                                            "name", msg.get("social.talk.lore." + key)),
                                    Placeholder.component(
                                            "state",
                                            msg.get(
                                                    on
                                                            ? "social.talk.lore_on"
                                                            : "social.talk.lore_off"))),
                            List.of(msg.get("social.talk.lore." + key + "_tip"))),
                    e -> {
                        TalkStore.ListPrefs next = new TalkStore.ListPrefs(sort(prefs), bits ^ bit);
                        savePrefs(player, next, () -> prefsMenu(player, next));
                    });
        }
        menu.button(
                18,
                Icons.of(Material.ARROW, msg.get("social.talk.btn_list"), List.of()),
                e -> open(player));
        menu.button(
                26,
                Icons.of(Material.MILK_BUCKET, msg.get("social.talk.lore_reset"), List.of()),
                e -> {
                    TalkStore.ListPrefs next = new TalkStore.ListPrefs(sort(prefs), -1);
                    savePrefs(player, next, () -> prefsMenu(player, next));
                });
        menu.open(player);
    }

    // ------------------------------------------------------------------ room list

    private record Loaded(List<TalkStore.Room> rooms, TalkStore.ListPrefs prefs) {}

    public void open(Player player) {
        open(player, 0);
    }

    private void open(Player player, int page) {
        Social social = talk.social();
        UUID self = player.getUniqueId();
        social.then(
                player,
                talk.store().rooms(self).thenCombine(talk.store().listPrefs(self), Loaded::new),
                l -> show(player, sorted(l.rooms(), sort(l.prefs()), self), page, l.prefs()));
    }

    private void show(
            Player player, List<TalkStore.Room> rooms, int page, TalkStore.ListPrefs prefs) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        int bits = lore(prefs);
        int pages = Math.max(1, (rooms.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg.get(
                                "social.talk.list_title",
                                Social.text("page", shown + 1),
                                Social.text("pages", pages)),
                        6);
        menu.onBack(() -> open(player, shown));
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
                            msg.get(isOn ? "social.talk.room_on" : "social.talk.room_click"),
                            bits);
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
                        org.bukkit.event.inventory.ClickType click = e.getClick();
                        if (click == org.bukkit.event.inventory.ClickType.DROP
                                || click == org.bukkit.event.inventory.ClickType.CONTROL_DROP) {
                            if (room.kind().equals(TalkStore.OPEN)) {
                                talk.openSettings(player, room.id());
                            }
                        } else if (e.isShiftClick() && e.isRightClick()) {
                            social.then(
                                    player,
                                    talk.store().pin(room.id(), self, !room.pinned()),
                                    v -> {
                                        social.send(
                                                player,
                                                room.pinned()
                                                        ? "social.talk.unpinned"
                                                        : "social.talk.pinned");
                                        open(player, shown);
                                    });
                        } else if (e.isShiftClick()) {
                            talk.rooms()
                                    .leave(
                                            player,
                                            room.id(),
                                            () -> open(player, shown),
                                            () -> open(player, shown));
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
                    e -> show(player, rooms, shown - 1, prefs));
        }
        if (shown < pages - 1) {
            menu.button(
                    50,
                    Icons.of(Material.ARROW, msg.get("social.next"), List.of()),
                    e -> show(player, rooms, shown + 1, prefs));
        }
        String sort = sort(prefs);
        List<Component> sortLore = new ArrayList<>();
        for (String s : SORTS) {
            sortLore.add(
                    msg.get(
                            s.equals(sort) ? "social.talk.sort_line_on" : "social.talk.sort_line",
                            Placeholder.component("name", msg.get("social.talk.sort." + s))));
        }
        sortLore.add(msg.get("social.talk.sort_click"));
        menu.button(
                36,
                Icons.of(
                        Material.HOPPER,
                        msg.get(
                                "social.talk.btn_sort",
                                Placeholder.component("name", msg.get("social.talk.sort." + sort))),
                        sortLore),
                e -> {
                    int i = SORTS.indexOf(sort);
                    int n = SORTS.size();
                    String next = SORTS.get(((e.isRightClick() ? i - 1 : i + 1) % n + n) % n);
                    TalkStore.ListPrefs p = new TalkStore.ListPrefs(next, prefs.lore());
                    savePrefs(player, p, () -> open(player, 0));
                });
        menu.button(
                37,
                Icons.of(
                        Material.SPYGLASS,
                        msg.get("social.talk.btn_lore"),
                        List.of(msg.get("social.talk.btn_lore_tip"))),
                e -> prefsMenu(player, prefs));
        menu.button(
                38,
                Icons.of(
                        Material.BOOK,
                        msg.get("social.talk.btn_keys"),
                        List.of(
                                msg.get("social.talk.keys_1"),
                                msg.get("social.talk.keys_2"),
                                msg.get("social.talk.keys_3"),
                                msg.get("social.talk.keys_4"),
                                msg.get("social.talk.keys_5"))),
                null);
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
            MessageService msg, TalkStore.Room room, UUID self, Component click, int bits) {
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
        if (room.pinned()) {
            lore.add(msg.get("social.talk.room_pinned"));
        }
        if ((bits & KIND) != 0) {
            lore.add(msg.get("social.talk.room_kind." + room.kind()));
        }
        TalkStore.Msg last = room.last();
        if ((bits & LAST) != 0) {
            if (last == null) {
                lore.add(msg.get("social.talk.room_no_message"));
            } else {
                int cut = (bits & LONG) != 0 ? 90 : 30;
                String body =
                        last.body().length() > cut
                                ? last.body().substring(0, cut) + "…"
                                : last.body();
                lore.add(
                        msg.get(
                                last.sender() == null
                                        ? "social.talk.room_last_notice"
                                        : "social.talk.room_last",
                                Social.name(last.senderName()),
                                Social.text("text", body)));
            }
        }
        if ((bits & TIME) != 0 && last != null) {
            lore.add(
                    msg.get(
                            "social.talk.room_time",
                            Placeholder.component("ago", Icons.ago(msg, last.at()))));
        }
        if ((bits & UNREAD) != 0 && room.unread() > 0) {
            lore.add(msg.get("social.talk.room_unread", Social.text("count", room.unread())));
        }
        if ((bits & MEMBERS) != 0 && TalkStore.named(room.kind())) {
            List<String> names =
                    room.members().stream().map(TalkStore.Member::name).limit(5).toList();
            int more = room.members().size() - names.size();
            lore.add(
                    msg.get(
                            more > 0 ? "social.talk.room_members_more" : "social.talk.room_members",
                            Social.text("names", String.join(", ", names)),
                            Social.text("more", more)));
        }
        if ((bits & ROLE) != 0 && room.kind().equals(TalkStore.OPEN)) {
            TalkStore.Member me = room.member(self);
            lore.add(
                    msg.get(
                            self.equals(room.owner())
                                    ? "social.talk.room_role_owner"
                                    : me != null && me.manager()
                                            ? "social.talk.room_role_manager"
                                            : "social.talk.room_role_member"));
        }
        if ((bits & HINTS) != 0) {
            lore.add(click);
            lore.add(
                    msg.get(
                            TalkStore.named(room.kind())
                                    ? "social.talk.room_leave_hint"
                                    : "social.talk.room_clear_hint"));
            lore.add(
                    msg.get(
                            room.pinned()
                                    ? "social.talk.room_unpin_hint"
                                    : "social.talk.room_pin_hint"));
            if (room.kind().equals(TalkStore.OPEN)) {
                lore.add(msg.get("social.talk.room_settings_hint"));
            }
        }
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
        social.then(
                player,
                talk.store().openRooms(OPEN_LOAD, social.balance().openMax()),
                rooms -> showOpen(player, rooms, 0));
    }

    private void showOpen(Player player, List<TalkStore.OpenRoom> rooms, int page) {
        Social social = talk.social();
        MessageService msg = social.api().messages();
        int per = 45;
        int pages = Math.max(1, (rooms.size() + per - 1) / per);
        int shown = Math.clamp(page, 0, pages - 1);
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
            int max = room.max();
            List<Component> lore = new ArrayList<>();
            String intro = room.intro();
            if (intro != null) {
                lore.add(msg.get("social.talk.open_intro", Social.text("text", intro)));
            }
            lore.add(msg.get("social.talk.set_info_id", Social.text("id", room.id())));
            if (room.locked()) {
                lore.add(msg.get("social.talk.set_info_locked"));
            }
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
        menu.button(
                47,
                Icons.of(
                        Material.ENDER_PEARL,
                        msg.get("social.talk.btn_join_number"),
                        List.of(msg.get("social.talk.btn_join_number_tip"))),
                e -> askNumber(player));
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

    /** Asks for a room number and joins that open chat room (private rooms too). */
    private void askNumber(Player player) {
        MessageService msg = talk.social().api().messages();
        talk.social()
                .api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.btn_join_number"),
                        List.of(msg.get("social.talk.join_number_body")),
                        msg.get("social.talk.join_number_label"),
                        "",
                        12,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        text -> {
                            long id;
                            try {
                                id = Long.parseLong(text.strip().replace("#", ""));
                            } catch (NumberFormatException ex) {
                                talk.social().send(player, "social.talk.join_number_bad");
                                return;
                            }
                            talk.joinNumber(player, id);
                        });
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
