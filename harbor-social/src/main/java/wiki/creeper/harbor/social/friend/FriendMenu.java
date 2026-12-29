package wiki.creeper.harbor.social.friend;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.profile.ProfileMenu;
import wiki.creeper.harbor.social.profile.ProfileStore;

/**
 * The friend list (/친구): friends online first with the server, island and status, then offline; a
 * click gives the choices (talk, profile, best friend, remove). The bottom row has the requests,
 * adding by name or code, the own code and the block list. Main thread.
 */
public final class FriendMenu {

    private static final int PER_PAGE = 36;

    /** Opens Sora Talk with a friend, or a profile. */
    public interface Links {
        void talk(Player player, PlayerRef friend);

        void profile(Player player, PlayerRef friend);
    }

    private final Social social;
    private final FriendService friends;
    private final Presence presence;
    private final ProfileStore profiles;
    private final Links links;

    public FriendMenu(
            Social social,
            FriendService friends,
            Presence presence,
            ProfileStore profiles,
            Links links) {
        this.social = social;
        this.friends = friends;
        this.presence = presence;
        this.profiles = profiles;
        this.links = links;
    }

    private record Loaded(
            List<FriendStore.Friend> friends,
            Map<UUID, Presence.Where> where,
            List<PlayerRef> requests) {}

    public void open(Player player) {
        UUID self = player.getUniqueId();
        CompletableFuture<List<FriendStore.Friend>> list = friends.store().friends(self);
        CompletableFuture<List<PlayerRef>> requests = friends.store().incoming(self);
        CompletableFuture<Loaded> all =
                list.thenCompose(
                        l ->
                                presence.lookup(l.stream().map(FriendStore.Friend::uuid).toList())
                                        .thenCombine(requests, (w, r) -> new Loaded(l, w, r)));
        social.then(player, all, loaded -> show(player, loaded, 0));
    }

    private void show(Player player, Loaded loaded, int page) {
        MessageService msg = social.api().messages();
        List<FriendStore.Friend> sorted = new ArrayList<>(loaded.friends());
        sorted.sort(
                (a, b) -> {
                    boolean ao = loaded.where().containsKey(a.uuid());
                    boolean bo = loaded.where().containsKey(b.uuid());
                    return ao == bo ? 0 : ao ? -1 : 1;
                });
        int online =
                (int) sorted.stream().filter(f -> loaded.where().containsKey(f.uuid())).count();
        int pages = Math.max(1, (sorted.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg.get(
                                "social.friend.menu_title",
                                Social.text("online", online),
                                Social.text("count", sorted.size()),
                                Social.text("max", social.balance().friendMax())),
                        6);
        menu.onBack(() -> open(player));
        if (sorted.isEmpty()) {
            menu.button(
                    22,
                    Icons.of(
                            Material.TOTEM_OF_UNDYING,
                            msg.get("social.friend.menu_empty"),
                            List.of(msg.get("social.friend.menu_empty_tip"))),
                    null);
        }
        for (int i = 0; i < PER_PAGE && shown * PER_PAGE + i < sorted.size(); i++) {
            FriendStore.Friend f = sorted.get(shown * PER_PAGE + i);
            Presence.Where where = loaded.where().get(f.uuid());
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, sorted.size() - shown * PER_PAGE, 0, 4, 9),
                    icon(msg, f, where),
                    e -> {
                        if (where != null
                                && e.isShiftClick()
                                && e.isLeftClick()
                                && social.api().parties().isPresent()) {
                            menu.afterClick(
                                    player,
                                    () -> {
                                        player.closeInventory();
                                        player.performCommand("파티 초대 " + f.name());
                                    });
                        } else choices(player, f);
                    });
        }
        menu.button(
                45,
                Icons.counted(
                        Icons.of(
                                Material.WRITABLE_BOOK,
                                msg.get(
                                        "social.friend.btn_requests",
                                        Social.text("count", loaded.requests().size())),
                                List.of(msg.get("social.friend.btn_requests_tip"))),
                        loaded.requests().size()),
                e -> requests(player, loaded.requests()));
        menu.button(
                46,
                Icons.of(
                        Material.EMERALD,
                        msg.get("social.friend.btn_add"),
                        List.of(msg.get("social.friend.btn_add_tip"))),
                e -> askName(player));
        menu.button(
                47,
                Icons.of(
                        Material.PAPER,
                        msg.get("social.friend.btn_code"),
                        List.of(msg.get("social.friend.btn_code_tip"))),
                e -> askCode(player));
        if (shown > 0) {
            menu.button(
                    48,
                    Icons.of(Material.ARROW, msg.get("social.prev"), List.of()),
                    e -> show(player, loaded, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    50,
                    Icons.of(Material.ARROW, msg.get("social.next"), List.of()),
                    e -> show(player, loaded, shown + 1));
        }
        menu.button(
                52,
                Icons.of(Material.BARRIER, msg.get("social.friend.btn_blocked"), List.of()),
                e -> blocked(player));
        menu.button(
                53,
                Icons.of(Material.NAUTILUS_SHELL, msg.get("social.friend.btn_talk"), List.of()),
                e -> player.performCommand("톡"));
        menu.open(player);
    }

    private ItemStack icon(
            MessageService msg,
            FriendStore.Friend f,
            Presence.@org.jspecify.annotations.Nullable Where where) {
        List<Component> lore = new ArrayList<>();
        if (where == null) {
            lore.add(msg.get("social.friend.offline"));
        } else {
            lore.add(
                    msg.get(
                            "social.friend.online_at",
                            ProfileMenu.serverName(msg, where.server()),
                            Social.text("region", where.region().isEmpty() ? "-" : where.region()),
                            Placeholder.component(
                                    "status", msg.get("social.status." + where.status()))));
        }
        lore.add(
                msg.get(
                        "social.friend.since",
                        Social.text("date", Icons.date(f.since())),
                        Social.text("points", f.points())));
        lore.add(msg.get("social.friend.click"));
        if (where != null && social.api().parties().isPresent())
            lore.add(msg.get("social.friend.party_tip"));
        return Icons.head(
                f.uuid(),
                msg.get(
                        where == null ? "social.friend.name_off" : "social.friend.name_on",
                        Social.name(f.name())),
                lore);
    }

    private void choices(Player player, FriendStore.Friend f) {
        MessageService msg = social.api().messages();
        PlayerRef ref = new PlayerRef(f.uuid(), f.name());
        ChoiceMenu.show(
                social.api(),
                ChoiceMenu.Theme.FRIEND,
                player,
                msg.get("social.friend.choice_title", Social.name(f.name())),
                List.of(),
                List.of(
                        new Dialogs.Choice(msg.get("social.friend.choice_talk"), Component.empty()),
                        new Dialogs.Choice(
                                msg.get("social.friend.choice_profile"), Component.empty()),
                        new Dialogs.Choice(
                                msg.get("social.friend.choice_best"),
                                msg.get("social.friend.choice_best_tip")),
                        new Dialogs.Choice(
                                msg.get("social.friend.choice_remove"), Component.empty()),
                        new Dialogs.Choice(msg.get("companions.friend"), Component.empty()),
                        new Dialogs.Choice(msg.get("companions.invite"), Component.empty()),
                        new Dialogs.Choice(msg.get("companions.share"), Component.empty())),
                index -> {
                    switch (index) {
                        case 4 -> player.performCommand("친구 친밀도 " + ref.name());
                        case 5 -> player.performCommand("동행 퀘스트 초대 " + ref.name());
                        case 6 -> player.performCommand("동행 식탁 열기 " + ref.name());
                        case 0 -> links.talk(player, ref);
                        case 1 -> links.profile(player, ref);
                        case 2 ->
                                social.then(
                                        player,
                                        profiles.setBestFriend(player.getUniqueId(), f.uuid()),
                                        ok ->
                                                social.send(
                                                        player,
                                                        ok
                                                                ? "social.friend.best_set"
                                                                : "social.friend.not_friend",
                                                        Social.name(f.name())));
                        case 3 ->
                                social.api()
                                        .dialogs()
                                        .confirm(
                                                player,
                                                msg.get("social.friend.remove_title"),
                                                List.of(
                                                        msg.get(
                                                                "social.friend.remove_body",
                                                                Social.name(f.name()))),
                                                msg.get("social.yes"),
                                                msg.get("social.no"),
                                                yes -> {
                                                    if (yes) {
                                                        friends.remove(player, ref);
                                                    }
                                                });
                        default -> {}
                    }
                });
    }

    private void requests(Player player, List<PlayerRef> requests) {
        MessageService msg = social.api().messages();
        if (requests.isEmpty()) {
            social.send(player, "social.friend.no_requests");
            return;
        }
        Menu menu = new Menu(msg.get("social.friend.requests_title"), 6);
        for (int i = 0; i < 45 && i < requests.size(); i++) {
            PlayerRef r = requests.get(i);
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(i, requests.size(), 0, 5, 9),
                    Icons.head(
                            r.uuid(),
                            msg.get("social.friend.request_name", Social.name(r.name())),
                            List.of(msg.get("social.friend.request_tip"))),
                    e -> {
                        if (e.isRightClick()) {
                            friends.deny(player, r);
                        } else {
                            friends.accept(player, r);
                        }
                        player.closeInventory();
                    });
        }
        menu.open(player);
    }

    private void askName(Player player) {
        MessageService msg = social.api().messages();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.friend.add_title"),
                        List.of(msg.get("social.friend.add_body")),
                        msg.get("social.friend.add_label"),
                        "",
                        16,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        name -> {
                            if (!name.isBlank()) {
                                social.resolve(
                                        player, name.strip(), ref -> friends.request(player, ref));
                            }
                        });
    }

    private void askCode(Player player) {
        MessageService msg = social.api().messages();
        social.then(
                player,
                friends.store().code(player.getUniqueId()),
                code ->
                        social.api()
                                .dialogs()
                                .input(
                                        player,
                                        msg.get("social.friend.code_title"),
                                        List.of(
                                                msg.get(
                                                        "social.friend.code_body",
                                                        Social.text("code", code))),
                                        msg.get("social.friend.code_label"),
                                        "",
                                        6,
                                        false,
                                        msg.get("social.ok"),
                                        msg.get("social.cancel"),
                                        input -> {
                                            if (!input.isBlank()) {
                                                friends.byCode(player, input.strip());
                                            }
                                        }));
    }

    private void blocked(Player player) {
        MessageService msg = social.api().messages();
        social.then(
                player,
                friends.store().blocked(player.getUniqueId()),
                list -> {
                    if (list.isEmpty()) {
                        social.send(player, "social.friend.no_blocked");
                        return;
                    }
                    Menu menu = new Menu(msg.get("social.friend.blocked_title"), 6);
                    for (int i = 0; i < 45 && i < list.size(); i++) {
                        PlayerRef r = list.get(i);
                        menu.button(
                                wiki.creeper.harbor.core.gui.MenuGrid.slot(i, list.size(), 0, 5, 9),
                                Icons.head(
                                        r.uuid(),
                                        msg.get(
                                                "social.friend.request_name",
                                                Social.name(r.name())),
                                        List.of(msg.get("social.friend.unblock_tip"))),
                                e -> {
                                    friends.unblock(player, r);
                                    player.closeInventory();
                                });
                    }
                    menu.open(player);
                });
    }
}
