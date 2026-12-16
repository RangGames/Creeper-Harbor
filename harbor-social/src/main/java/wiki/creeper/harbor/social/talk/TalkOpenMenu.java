package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Open chat room settings, like an open chat of a messenger: title, intro, password, private (left
 * out of the open chat list, joined by room number or invitation), member limit, sub-owners,
 * sending members away (and letting them back), handing the room over and inviting friends. The
 * owner changes everything; sub-owners rename, edit the intro, send plain members away and let
 * people back; everyone sees the settings and members and may invite. Every action reloads the room
 * first, so rights are checked against the database. Main thread.
 */
final class TalkOpenMenu {

    /** Characters of an open chat intro (social_room.intro). */
    static final int INTRO_MAX = 100;

    /** Member limit step of the limit button. */
    private static final int MAX_STEP = 5;

    private final TalkService talk;
    private final Social social;
    private final TalkStore store;

    TalkOpenMenu(TalkService talk) {
        this.talk = talk;
        this.social = talk.social();
        this.store = talk.store();
    }

    private MessageService msg() {
        return social.api().messages();
    }

    private record Loaded(Optional<TalkStore.Room> room, Optional<TalkStore.OpenSettings> s) {}

    /** Reloads the room and its settings; tells the player if it is gone or not an open chat. */
    private void load(
            Player player,
            long roomId,
            java.util.function.BiConsumer<TalkStore.Room, TalkStore.OpenSettings> then) {
        social.then(
                player,
                store.room(roomId, player.getUniqueId())
                        .thenCombine(store.settings(roomId), Loaded::new),
                loaded -> {
                    if (loaded.room().isEmpty() || loaded.s().isEmpty()) {
                        social.send(player, "social.talk.no_room");
                        return;
                    }
                    then.accept(loaded.room().get(), loaded.s().get());
                });
    }

    // ------------------------------------------------------------------ settings

    void open(Player player, long roomId) {
        load(player, roomId, (room, s) -> show(player, room, s));
    }

    private void show(Player player, TalkStore.Room room, TalkStore.OpenSettings s) {
        MessageService msg = msg();
        UUID self = player.getUniqueId();
        boolean owner = self.equals(room.owner());
        boolean staff = room.staff(self);
        int defaultMax = social.balance().openMax();
        int max = s.max(defaultMax);
        long id = room.id();
        Menu menu = new Menu(msg.get("social.talk.set_title"), 6);
        menu.onBack(() -> open(player, id));

        menu.button(4, Icons.of(Material.NAUTILUS_SHELL, info(room), lore(room, s, max)), null);

        Component staffOnly = msg.get("social.talk.set_staff_only");
        Component ownerOnly = msg.get("social.talk.set_owner_only");
        // Title
        menu.button(
                19,
                Icons.of(
                        Material.NAME_TAG,
                        msg.get("social.talk.btn_rename"),
                        List.of(staff ? msg.get("social.talk.set_click") : staffOnly)),
                staff ? e -> talk.rooms().rename(player, id, () -> open(player, id)) : null);
        // Intro
        String intro = s.intro();
        menu.button(
                20,
                Icons.of(
                        Material.WRITABLE_BOOK,
                        msg.get("social.talk.set_intro"),
                        List.of(
                                intro == null
                                        ? msg.get("social.talk.set_intro_none")
                                        : msg.get(
                                                "social.talk.set_intro_now",
                                                Social.text("text", intro)),
                                staff ? msg.get("social.talk.set_click") : staffOnly)),
                staff ? e -> editIntro(player, id, intro) : null);
        // Password
        String pw = s.password();
        List<Component> pwLore = new ArrayList<>();
        pwLore.add(
                pw == null
                        ? msg.get("social.talk.set_pw_none")
                        : staff
                                ? msg.get("social.talk.set_pw_now", Social.text("text", pw))
                                : msg.get("social.talk.set_pw_on"));
        pwLore.add(owner ? msg.get("social.talk.set_pw_click") : ownerOnly);
        menu.button(
                21,
                Icons.of(Material.TRIPWIRE_HOOK, msg.get("social.talk.set_pw"), pwLore),
                owner ? e -> editPassword(player, id, pw) : null);
        // Private
        menu.button(
                22,
                Icons.of(
                        s.hidden() ? Material.ENDER_PEARL : Material.ENDER_EYE,
                        msg.get(
                                s.hidden()
                                        ? "social.talk.set_hidden_on"
                                        : "social.talk.set_hidden_off"),
                        List.of(
                                msg.get("social.talk.set_hidden_tip"),
                                owner ? msg.get("social.talk.set_click") : ownerOnly)),
                owner
                        ? e ->
                                save(
                                        player,
                                        id,
                                        new TalkStore.OpenSettings(pw, !s.hidden(), s.max(), intro),
                                        s.hidden()
                                                ? "social.talk.n_public"
                                                : "social.talk.n_hidden",
                                        null)
                        : null);
        // Member limit
        int low = Math.max(2, room.members().size());
        menu.button(
                23,
                Icons.of(
                        Material.OAK_SIGN,
                        msg.get("social.talk.set_max", Social.text("max", max)),
                        List.of(
                                msg.get(
                                        "social.talk.set_max_tip",
                                        Social.text("low", low),
                                        Social.text("high", defaultMax)),
                                owner ? msg.get("social.talk.set_max_click") : ownerOnly)),
                owner
                        ? e -> {
                            int next =
                                    Math.clamp(
                                            max + (e.isRightClick() ? -MAX_STEP : MAX_STEP),
                                            low,
                                            defaultMax);
                            if (next == max) {
                                return;
                            }
                            save(
                                    player,
                                    id,
                                    new TalkStore.OpenSettings(
                                            pw, s.hidden(), next >= defaultMax ? 0 : next, intro),
                                    "social.talk.n_max",
                                    Social.text("max", next));
                        }
                        : null);
        // Invite
        menu.button(
                24,
                Icons.of(
                        Material.EMERALD,
                        msg.get("social.talk.set_invite"),
                        List.of(msg.get("social.talk.set_invite_tip"))),
                e -> pickFriend(player, id));
        // Sent away
        menu.button(
                25,
                Icons.of(
                        Material.MILK_BUCKET,
                        msg.get("social.talk.set_bans"),
                        List.of(staff ? msg.get("social.talk.set_bans_tip") : staffOnly)),
                staff ? e -> bans(player, id) : null);
        // Members
        menu.button(
                31,
                Icons.of(
                        Material.PLAYER_HEAD,
                        msg.get(
                                "social.talk.set_members",
                                Social.text("count", room.members().size())),
                        List.of(
                                msg.get(
                                        staff
                                                ? "social.talk.set_members_staff"
                                                : "social.talk.set_members_tip"))),
                e -> members(player, id, 0));

        menu.button(
                45,
                Icons.of(Material.ARROW, msg.get("social.talk.btn_list"), List.of()),
                e -> talk.openMenu(player));
        menu.button(
                49,
                Icons.of(Material.WRITABLE_BOOK, msg.get("social.talk.btn_chat"), List.of()),
                e -> talk.openRoom(player, id));
        menu.button(
                53,
                Icons.of(Material.OAK_DOOR, msg.get("social.talk.btn_leave"), List.of()),
                e ->
                        talk.rooms()
                                .leave(
                                        player,
                                        id,
                                        () -> open(player, id),
                                        () -> talk.openMenu(player)));
        menu.open(player);
    }

    private Component info(TalkStore.Room room) {
        String name = room.name();
        return msg().get("social.talk.open_name", Social.name(name == null ? "" : name));
    }

    private List<Component> lore(TalkStore.Room room, TalkStore.OpenSettings s, int max) {
        MessageService msg = msg();
        List<Component> lore = new ArrayList<>();
        UUID owner = room.owner();
        TalkStore.Member o = owner == null ? null : room.member(owner);
        if (o != null) {
            lore.add(msg.get("social.talk.open_owner", Social.name(o.name())));
        }
        List<String> managers =
                room.members().stream()
                        .filter(TalkStore.Member::manager)
                        .map(TalkStore.Member::name)
                        .toList();
        if (!managers.isEmpty()) {
            lore.add(
                    msg.get(
                            "social.talk.set_info_managers",
                            Social.text("names", String.join(", ", managers))));
        }
        lore.add(
                msg.get(
                        "social.talk.open_members",
                        Social.text("count", room.members().size()),
                        Social.text("max", max)));
        lore.add(
                msg.get(
                        s.hidden()
                                ? "social.talk.set_info_hidden"
                                : "social.talk.set_info_public"));
        lore.add(
                msg.get(
                        s.password() == null
                                ? "social.talk.set_info_open"
                                : "social.talk.set_info_locked"));
        String intro = s.intro();
        if (intro != null) {
            lore.add(msg.get("social.talk.open_intro", Social.text("text", intro)));
        }
        return lore;
    }

    private void save(
            Player player,
            long roomId,
            TalkStore.OpenSettings next,
            String noticeKey,
            net.kyori.adventure.text.minimessage.tag.resolver.@Nullable TagResolver extra) {
        load(
                player,
                roomId,
                (room, s) -> {
                    if (!player.getUniqueId().equals(room.owner())) {
                        social.send(player, "social.talk.set_owner_only_msg");
                        return;
                    }
                    social.then(
                            player,
                            store.saveSettings(roomId, next),
                            v -> {
                                talk.notice(
                                        roomId,
                                        extra == null
                                                ? talk.plain(noticeKey)
                                                : talk.plain(noticeKey, extra));
                                talk.roomChanged(roomId, null);
                                open(player, roomId);
                            });
                });
    }

    private void editIntro(Player player, long roomId, @Nullable String now) {
        MessageService msg = msg();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.set_intro"),
                        List.of(msg.get("social.talk.set_intro_body")),
                        msg.get("social.talk.set_intro_label"),
                        now == null ? "" : now,
                        INTRO_MAX,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        text -> {
                            String intro = ProfileMenu.clean(text, INTRO_MAX);
                            load(
                                    player,
                                    roomId,
                                    (room, s) -> {
                                        if (!room.staff(player.getUniqueId())) {
                                            social.send(player, "social.talk.rename_staff_only");
                                            return;
                                        }
                                        social.then(
                                                player,
                                                store.saveSettings(
                                                        roomId,
                                                        new TalkStore.OpenSettings(
                                                                s.password(),
                                                                s.hidden(),
                                                                s.max(),
                                                                intro.isEmpty() ? null : intro)),
                                                v -> {
                                                    talk.notice(
                                                            roomId,
                                                            talk.plain(
                                                                    "social.talk.n_intro",
                                                                    Social.name(player.getName())));
                                                    talk.roomChanged(roomId, null);
                                                    open(player, roomId);
                                                });
                                    });
                        });
    }

    private void editPassword(Player player, long roomId, @Nullable String now) {
        MessageService msg = msg();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.talk.set_pw"),
                        List.of(msg.get("social.talk.set_pw_body")),
                        msg.get("social.talk.password_label"),
                        now == null ? "" : now,
                        TalkRooms.PASSWORD_MAX,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        text -> {
                            String pw = text.strip();
                            load(
                                    player,
                                    roomId,
                                    (room, s) ->
                                            save(
                                                    player,
                                                    roomId,
                                                    new TalkStore.OpenSettings(
                                                            pw.isEmpty() ? null : pw,
                                                            s.hidden(),
                                                            s.max(),
                                                            s.intro()),
                                                    pw.isEmpty()
                                                            ? "social.talk.n_pw_off"
                                                            : "social.talk.n_pw_on",
                                                    null));
                        });
    }

    // ------------------------------------------------------------------ members

    private void members(Player player, long roomId, int page) {
        load(
                player,
                roomId,
                (room, s) -> {
                    MessageService msg = msg();
                    UUID self = player.getUniqueId();
                    List<TalkStore.Member> all = sorted(room);
                    int per = 45;
                    int pages = Math.max(1, (all.size() + per - 1) / per);
                    int shown = Math.clamp(page, 0, pages - 1);
                    Menu menu =
                            new Menu(
                                    msg.get(
                                            "social.talk.members_title",
                                            Social.text("count", all.size())),
                                    6);
                    menu.onBack(() -> members(player, roomId, shown));
                    for (int i = 0; i < per && shown * per + i < all.size(); i++) {
                        TalkStore.Member m = all.get(shown * per + i);
                        List<Component> lore = new ArrayList<>();
                        lore.add(msg.get(roleKey(room, m)));
                        if (m.uuid().equals(self)) {
                            lore.add(msg.get("social.talk.member_me"));
                        } else {
                            lore.add(msg.get("social.talk.member_click"));
                        }
                        menu.button(
                                wiki.creeper.harbor.core.gui.MenuGrid.slot(
                                        i, all.size() - shown * per, 0, 5, 9),
                                Icons.head(
                                        m.uuid(),
                                        msg.get("social.talk.pick_name", Social.name(m.name())),
                                        lore),
                                m.uuid().equals(self)
                                        ? null
                                        : e -> member(player, roomId, m.uuid(), shown));
                    }
                    menu.button(
                            45,
                            Icons.of(Material.ARROW, msg.get("social.talk.set_back"), List.of()),
                            e -> open(player, roomId));
                    if (shown > 0) {
                        menu.button(
                                48,
                                Icons.of(Material.ARROW, msg.get("social.prev"), List.of()),
                                e -> members(player, roomId, shown - 1));
                    }
                    if (shown < pages - 1) {
                        menu.button(
                                50,
                                Icons.of(Material.ARROW, msg.get("social.next"), List.of()),
                                e -> members(player, roomId, shown + 1));
                    }
                    menu.open(player);
                });
    }

    /** Owner first, then sub-owners, then everyone in the order they came in. */
    private static List<TalkStore.Member> sorted(TalkStore.Room room) {
        List<TalkStore.Member> out = new ArrayList<>(room.members());
        out.sort(
                java.util.Comparator.comparingInt(
                        m -> m.uuid().equals(room.owner()) ? 0 : m.manager() ? 1 : 2));
        return out;
    }

    private static String roleKey(TalkStore.Room room, TalkStore.Member m) {
        return m.uuid().equals(room.owner())
                ? "social.talk.role_owner"
                : m.manager() ? "social.talk.role_manager" : "social.talk.role_member";
    }

    /** What the player may do to another member. */
    private void member(Player player, long roomId, UUID target, int page) {
        load(
                player,
                roomId,
                (room, s) -> {
                    TalkStore.Member m = room.member(target);
                    if (m == null) {
                        members(player, roomId, page);
                        return;
                    }
                    MessageService msg = msg();
                    UUID self = player.getUniqueId();
                    boolean owner = self.equals(room.owner());
                    boolean targetOwner = target.equals(room.owner());
                    boolean mayKick = !targetOwner && (owner || (room.staff(self) && !m.manager()));
                    Menu menu =
                            new Menu(msg.get("social.talk.member_title", Social.name(m.name())), 3);
                    menu.onBack(() -> member(player, roomId, target, page));
                    menu.button(
                            10,
                            Icons.head(
                                    target,
                                    msg.get("social.talk.btn_profile", Social.name(m.name())),
                                    List.of(msg.get(roleKey(room, m)))),
                            e ->
                                    talk.profileOpener()
                                            .open(player, new PlayerRef(target, m.name())));
                    if (owner && !targetOwner) {
                        menu.button(
                                12,
                                Icons.of(
                                        m.manager() ? Material.GRAY_DYE : Material.GOLD_NUGGET,
                                        msg.get(
                                                m.manager()
                                                        ? "social.talk.btn_unmanager"
                                                        : "social.talk.btn_manager"),
                                        List.of(msg.get("social.talk.btn_manager_tip"))),
                                e -> setManager(player, roomId, m, !m.manager(), page));
                        menu.button(
                                14,
                                Icons.of(
                                        Material.GOLDEN_HELMET,
                                        msg.get("social.talk.btn_transfer"),
                                        List.of(msg.get("social.talk.btn_transfer_tip"))),
                                e -> transfer(player, roomId, m, page));
                    }
                    if (mayKick) {
                        menu.button(
                                16,
                                Icons.of(
                                        Material.IRON_DOOR,
                                        msg.get("social.talk.btn_kick"),
                                        List.of(msg.get("social.talk.btn_kick_tip"))),
                                e -> kick(player, roomId, m, page));
                    }
                    menu.button(
                            22,
                            Icons.of(Material.ARROW, msg.get("social.talk.set_back"), List.of()),
                            e -> members(player, roomId, page));
                    menu.open(player);
                });
    }

    private void setManager(Player player, long roomId, TalkStore.Member m, boolean on, int page) {
        load(
                player,
                roomId,
                (room, s) -> {
                    if (!player.getUniqueId().equals(room.owner())
                            || room.member(m.uuid()) == null) {
                        social.send(player, "social.talk.set_owner_only_msg");
                        return;
                    }
                    social.then(
                            player,
                            store.role(roomId, m.uuid(), on ? TalkStore.MANAGER : TalkStore.MEMBER),
                            v -> {
                                talk.notice(
                                        roomId,
                                        talk.plain(
                                                on
                                                        ? "social.talk.n_manager"
                                                        : "social.talk.n_unmanager",
                                                Social.name(m.name())));
                                talk.roomChanged(roomId, null);
                                member(player, roomId, m.uuid(), page);
                            });
                });
    }

    private void transfer(Player player, long roomId, TalkStore.Member m, int page) {
        MessageService msg = msg();
        confirm(
                player,
                msg.get("social.talk.btn_transfer"),
                msg.get("social.talk.transfer_body", Social.name(m.name())),
                () -> member(player, roomId, m.uuid(), page),
                () ->
                        load(
                                player,
                                roomId,
                                (room, s) -> {
                                    if (!player.getUniqueId().equals(room.owner())
                                            || room.member(m.uuid()) == null) {
                                        social.send(player, "social.talk.set_owner_only_msg");
                                        return;
                                    }
                                    social.then(
                                            player,
                                            store.transfer(roomId, m.uuid()),
                                            v -> {
                                                talk.notice(
                                                        roomId,
                                                        talk.plain(
                                                                "social.talk.n_transfer",
                                                                Social.name(player.getName()),
                                                                Social.text("next", m.name())));
                                                talk.roomChanged(roomId, null);
                                                open(player, roomId);
                                            });
                                }));
    }

    private void kick(Player player, long roomId, TalkStore.Member m, int page) {
        MessageService msg = msg();
        confirm(
                player,
                msg.get("social.talk.btn_kick"),
                msg.get("social.talk.kick_body", Social.name(m.name())),
                () -> member(player, roomId, m.uuid(), page),
                () ->
                        load(
                                player,
                                roomId,
                                (room, s) -> {
                                    UUID self = player.getUniqueId();
                                    TalkStore.Member now = room.member(m.uuid());
                                    boolean may =
                                            now != null
                                                    && !m.uuid().equals(room.owner())
                                                    && (self.equals(room.owner())
                                                            || (room.staff(self)
                                                                    && !now.manager()));
                                    if (!may) {
                                        social.send(player, "social.talk.kick_no");
                                        return;
                                    }
                                    social.then(
                                            player,
                                            store.kick(roomId, m.uuid()),
                                            v -> {
                                                talk.notice(
                                                        roomId,
                                                        talk.plain(
                                                                "social.talk.n_kick",
                                                                Social.name(m.name())));
                                                talk.roomChanged(roomId, m.uuid());
                                                members(player, roomId, page);
                                            });
                                }));
    }

    private void confirm(
            Player player, Component title, Component body, Runnable no, Runnable yes) {
        MessageService msg = msg();
        social.api()
                .dialogs()
                .confirm(
                        player,
                        title,
                        List.of(body),
                        msg.get("social.yes"),
                        msg.get("social.no"),
                        ok -> {
                            if (ok) {
                                yes.run();
                            } else {
                                no.run();
                            }
                        });
    }

    // ------------------------------------------------------------------ sent away

    private void bans(Player player, long roomId) {
        load(
                player,
                roomId,
                (room, s) ->
                        social.then(
                                player,
                                store.bans(roomId),
                                list -> {
                                    MessageService msg = msg();
                                    Menu menu =
                                            new Menu(
                                                    msg.get(
                                                            "social.talk.bans_title",
                                                            Social.text("count", list.size())),
                                                    6);
                                    menu.onBack(() -> bans(player, roomId));
                                    if (list.isEmpty()) {
                                        menu.button(
                                                22,
                                                Icons.of(
                                                        Material.MILK_BUCKET,
                                                        msg.get("social.talk.bans_empty"),
                                                        List.of()),
                                                null);
                                    }
                                    for (int i = 0; i < 45 && i < list.size(); i++) {
                                        TalkStore.Member b = list.get(i);
                                        menu.button(
                                                i,
                                                Icons.head(
                                                        b.uuid(),
                                                        msg.get(
                                                                "social.talk.pick_name",
                                                                Social.name(b.name())),
                                                        List.of(msg.get("social.talk.bans_click"))),
                                                e -> unban(player, roomId, b));
                                    }
                                    menu.button(
                                            45,
                                            Icons.of(
                                                    Material.ARROW,
                                                    msg.get("social.talk.set_back"),
                                                    List.of()),
                                            e -> open(player, roomId));
                                    menu.open(player);
                                }));
    }

    private void unban(Player player, long roomId, TalkStore.Member b) {
        load(
                player,
                roomId,
                (room, s) -> {
                    if (!room.staff(player.getUniqueId())) {
                        social.send(player, "social.talk.kick_no");
                        return;
                    }
                    social.then(
                            player,
                            store.unban(roomId, b.uuid()),
                            v -> {
                                social.send(player, "social.talk.unbanned", Social.name(b.name()));
                                bans(player, roomId);
                            });
                });
    }

    // ------------------------------------------------------------------ invite

    private void pickFriend(Player player, long roomId) {
        social.then(
                player,
                talk.friends().store().friends(player.getUniqueId()),
                list -> {
                    MessageService msg = msg();
                    if (list.isEmpty()) {
                        social.send(player, "social.talk.no_friends");
                        return;
                    }
                    Menu menu = new Menu(msg.get("social.talk.set_invite"), 6);
                    for (int i = 0; i < 45 && i < list.size(); i++) {
                        var f = list.get(i);
                        menu.button(
                                i,
                                Icons.head(
                                        f.uuid(),
                                        msg.get("social.talk.pick_name", Social.name(f.name())),
                                        List.of(msg.get("social.talk.invite_click"))),
                                e -> {
                                    talk.rooms()
                                            .invite(
                                                    player,
                                                    roomId,
                                                    new PlayerRef(f.uuid(), f.name()));
                                    player.closeInventory();
                                });
                    }
                    menu.button(
                            45,
                            Icons.of(Material.ARROW, msg.get("social.talk.set_back"), List.of()),
                            e -> open(player, roomId));
                    menu.open(player);
                });
    }
}
