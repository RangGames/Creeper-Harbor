package wiki.creeper.harbor.social.profile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.pop.PopService;
import wiki.creeper.harbor.social.pop.PopStore;

/**
 * The profile screen (/정보): one page with the player's head, title, job, collection, popularity,
 * praise cards, play time and the newest guestbook lines. Someone else's profile has buttons to
 * give a heart or a praise card, ask for friendship, become a fan, talk and write in the guestbook;
 * one's own has the introduction, best friend and friend code. Main thread.
 */
public final class ProfileMenu {

    private static final Material[] PRAISE_ICONS = {
        Material.POPPY,
        Material.FISHING_ROD,
        Material.COOKED_COD,
        Material.LEATHER_CHESTPLATE,
        Material.SLIME_BALL
    };

    private final Social social;
    private final ProfileStore store;
    private final ProfileFacts facts;
    private final Presence presence;
    private final FriendService friends;
    private final PopService pop;
    private final BiConsumer<Player, PlayerRef> talk;

    public ProfileMenu(
            Social social,
            ProfileStore store,
            ProfileFacts facts,
            Presence presence,
            FriendService friends,
            PopService pop,
            BiConsumer<Player, PlayerRef> talk) {
        this.social = social;
        this.store = store;
        this.facts = facts;
        this.presence = presence;
        this.friends = friends;
        this.pop = pop;
        this.talk = talk;
    }

    public ProfileStore store() {
        return store;
    }

    private record Loaded(
            Optional<ProfileStore.View> view, Optional<Presence.Where> where, boolean fan) {}

    public void open(Player viewer, PlayerRef target) {
        UUID id = target.uuid();
        Player online = org.bukkit.Bukkit.getPlayer(id);
        if (online != null) {
            // Fresh figures for a player on this server before reading them back
            facts.save(online);
        }
        CompletableFuture<Optional<ProfileStore.View>> view = store.load(id);
        CompletableFuture<Optional<Presence.Where>> where = presence.lookup(id);
        CompletableFuture<Boolean> fan =
                viewer.getUniqueId().equals(id)
                        ? CompletableFuture.completedFuture(false)
                        : pop.store().isFan(viewer.getUniqueId(), id);
        var current = social.api().dialogs().reserve(viewer);
        social.then(
                viewer,
                CompletableFuture.allOf(view, where, fan)
                        .thenApply(v -> new Loaded(view.join(), where.join(), fan.join())),
                loaded -> {
                    if (!current.getAsBoolean()) return;
                    if (loaded.view().isEmpty()) {
                        social.send(viewer, "social.unknown_player", Social.name(target.name()));
                        return;
                    }
                    show(viewer, loaded.view().get(), loaded.where().orElse(null), loaded.fan());
                });
    }

    private void show(
            Player viewer,
            ProfileStore.View v,
            Presence.@org.jspecify.annotations.Nullable Where where,
            boolean fan) {
        MessageService msg = social.api().messages();
        boolean self = viewer.getUniqueId().equals(v.uuid());
        PlayerRef ref = new PlayerRef(v.uuid(), v.name());
        Runnable reopen = () -> open(viewer, ref);
        Menu menu = new Menu(msg.get("social.profile.title", Social.name(v.name())), 6);
        menu.onBack(reopen);

        // ---- head: name, title, intro, where
        List<Component> headLore = new ArrayList<>();
        String title = v.facts().getOrDefault("title", "");
        if (!title.isEmpty()) {
            headLore.add(MiniMessage.miniMessage().deserialize(title));
        }
        headLore.add(
                v.intro().isEmpty()
                        ? msg.get("social.profile.no_intro")
                        : msg.get("social.profile.intro", Social.text("intro", v.intro())));
        headLore.add(whereLine(msg, where, v));
        menu.button(
                4,
                Icons.head(
                        v.uuid(), msg.get("social.profile.name", Social.name(v.name())), headLore),
                null);

        // ---- figures
        Map<String, String> f = v.facts();
        List<Component> activities = new ArrayList<>();
        for (String key : List.of("fish", "cook", "gather", "explore", "collect")) {
            String n = f.getOrDefault(key, "0");
            int width = Math.clamp(Math.round(2 * Math.log1p((double) Long.parseLong(n))), 0, 10);
            activities.add(
                    msg.get(
                            "gather.graph." + key,
                            Social.text("bar", "▰".repeat(width) + "▱".repeat(10 - width)),
                            Social.text("count", n)));
        }
        menu.button(
                21, Icons.of(Material.COMPASS, msg.get("gather.graph.title"), activities), null);
        menu.button(
                19,
                Icons.of(
                        Material.FISHING_ROD,
                        msg.get("social.profile.job"),
                        List.of(
                                f.containsKey("job")
                                        ? msg.get(
                                                "social.profile.job_value",
                                                Social.text("job", f.get("job")),
                                                Social.text("level", f.getOrDefault("level", "1")))
                                        : msg.get("social.profile.unknown"))),
                null);
        menu.button(
                20,
                Icons.of(
                        Material.BOOK,
                        msg.get("social.profile.codex"),
                        List.of(
                                f.containsKey("codex")
                                        ? msg.get(
                                                "social.profile.codex_value",
                                                Social.text("percent", f.get("codex")))
                                        : msg.get("social.profile.unknown"))),
                null);
        menu.button(
                22,
                Icons.of(
                        Material.HEART_OF_THE_SEA,
                        msg.get("social.profile.popularity"),
                        List.of(
                                msg.get(
                                        "social.profile.popularity_value",
                                        Social.text("hearts", v.hearts()),
                                        Social.text("fans", v.fans())))),
                null);
        menu.button(
                24,
                Icons.of(
                        Material.TOTEM_OF_UNDYING,
                        msg.get("social.profile.friends"),
                        List.of(
                                msg.get(
                                        "social.profile.friends_value",
                                        Social.text("count", v.friends())),
                                v.bestFriend() == null
                                        ? msg.get("social.profile.no_best_friend")
                                        : msg.get(
                                                "social.profile.best_friend",
                                                Social.name(v.bestFriend())))),
                null);
        menu.button(
                25,
                Icons.of(
                        Material.CLOCK,
                        msg.get("social.profile.time"),
                        List.of(
                                msg.get(
                                        "social.profile.play_time",
                                        Placeholder.component(
                                                "time", Icons.hours(msg, v.playSeconds()))),
                                msg.get(
                                        "social.profile.first_join",
                                        Social.text("date", Icons.date(v.firstJoin()))))),
                null);

        // ---- praise cards
        for (int i = 0; i < PopStore.PRAISE_KINDS.size(); i++) {
            String kind = PopStore.PRAISE_KINDS.get(i);
            int count = v.praise().getOrDefault(kind, 0);
            menu.button(
                    29 + i,
                    Icons.counted(
                            Icons.of(
                                    PRAISE_ICONS[i],
                                    msg.get("social.praise.kinds." + kind),
                                    List.of(
                                            msg.get(
                                                    "social.profile.praise_count",
                                                    Social.text("count", count)))),
                            count),
                    null);
        }

        // ---- guestbook
        List<Component> guest = new ArrayList<>();
        if (v.guestbook().isEmpty()) {
            guest.add(msg.get("social.profile.guestbook_empty"));
        }
        for (ProfileStore.Guest g : v.guestbook()) {
            guest.add(
                    msg.get(
                            "social.profile.guestbook_line",
                            Social.name(g.writer()),
                            Social.text("body", g.body()),
                            Placeholder.component("ago", Icons.ago(msg, g.at()))));
        }
        guest.add(
                msg.get(
                        self
                                ? "social.profile.guestbook_hint_self"
                                : "social.profile.guestbook_hint"));
        menu.button(
                40,
                Icons.of(Material.WRITABLE_BOOK, msg.get("social.profile.guestbook"), guest),
                self ? null : e -> writeGuestbook(viewer, ref, reopen));

        // ---- buttons
        if (self) {
            selfButtons(menu, viewer, v, reopen);
        } else {
            otherButtons(menu, viewer, ref, fan, reopen);
        }
        menu.button(
                42,
                Icons.of(
                        Material.WHITE_BANNER,
                        Component.text("선단"),
                        List.of(Component.text("선단 조회 · 우클릭으로 초대"))),
                e -> {
                    boolean invite = !self && e.isRightClick();
                    menu.afterClick(
                            viewer,
                            () -> {
                                viewer.closeInventory();
                                viewer.performCommand(
                                        self
                                                ? "선단"
                                                : ("선단 " + (invite ? "초대 " : "조회 ") + ref.name()));
                            });
                });
        menu.open(viewer);
    }

    private Component whereLine(
            MessageService msg,
            Presence.@org.jspecify.annotations.Nullable Where where,
            ProfileStore.View v) {
        if (where == null) {
            return msg.get(
                    "social.profile.offline",
                    Placeholder.component("ago", Icons.ago(msg, v.lastJoin())));
        }
        return msg.get(
                "social.profile.online",
                serverName(msg, where.server()),
                Social.text("region", where.region().isEmpty() ? "-" : where.region()),
                Placeholder.component("status", msg.get("social.status." + where.status())));
    }

    /** The server's display name (messages social.servers.<id>, else the id). */
    public static TagResolver serverName(MessageService msg, String server) {
        String key = "social.servers." + server;
        return msg.has(key)
                ? Placeholder.component("server", msg.get(key))
                : Placeholder.unparsed("server", server);
    }

    private void selfButtons(Menu menu, Player viewer, ProfileStore.View v, Runnable reopen) {
        MessageService msg = social.api().messages();
        menu.button(
                46,
                Icons.of(
                        Material.NAME_TAG,
                        msg.get("social.profile.btn_intro"),
                        List.of(msg.get("social.profile.btn_intro_tip"))),
                e -> editIntro(viewer, v.intro(), reopen));
        menu.button(
                48,
                Icons.of(
                        Material.TOTEM_OF_UNDYING,
                        msg.get("social.profile.btn_best"),
                        List.of(msg.get("social.profile.btn_best_tip"))),
                e -> viewer.performCommand("친구"));
        menu.button(
                50,
                Icons.of(
                        Material.PAPER,
                        msg.get("social.profile.btn_code"),
                        List.of(msg.get("social.profile.btn_code_tip"))),
                e ->
                        menu.afterClick(
                                viewer,
                                () -> {
                                    viewer.closeInventory();
                                    viewer.performCommand("친구 코드");
                                }));
        menu.button(
                52,
                Icons.of(
                        Material.NAUTILUS_SHELL,
                        msg.get("social.profile.btn_talk_list"),
                        List.of()),
                e -> viewer.performCommand("톡"));
    }

    private void otherButtons(
            Menu menu, Player viewer, PlayerRef target, boolean fan, Runnable reopen) {
        MessageService msg = social.api().messages();
        boolean friend = friends.areFriends(viewer.getUniqueId(), target.uuid());
        menu.button(
                45,
                Icons.of(
                        Material.RED_DYE,
                        msg.get("social.profile.btn_heart"),
                        List.of(msg.get("social.profile.btn_heart_tip"))),
                e ->
                        menu.afterClick(
                                viewer,
                                () -> {
                                    viewer.closeInventory();
                                    pop.confirmHeart(viewer, target, reopen, reopen);
                                }));
        menu.button(
                46,
                Icons.of(
                        Material.PAPER,
                        msg.get("social.profile.btn_praise"),
                        List.of(msg.get("social.profile.btn_praise_tip"))),
                e -> pop.praise(viewer, target, reopen));
        menu.button(
                47,
                Icons.of(
                        friend ? Material.LIME_DYE : Material.EMERALD,
                        msg.get(
                                friend
                                        ? "social.profile.btn_friend_yes"
                                        : "social.profile.btn_friend"),
                        List.of()),
                friend
                        ? null
                        : e ->
                                menu.afterClick(
                                        viewer,
                                        () -> {
                                            viewer.closeInventory();
                                            friends.confirm(viewer, target, false, reopen);
                                        }));
        menu.button(
                48,
                Icons.of(
                        fan ? Material.GLOW_INK_SAC : Material.INK_SAC,
                        msg.get(fan ? "social.profile.btn_unfan" : "social.profile.btn_fan"),
                        List.of(msg.get("social.profile.btn_fan_tip"))),
                e ->
                        menu.afterClick(
                                viewer,
                                () -> {
                                    viewer.closeInventory();
                                    pop.confirmFan(viewer, target, reopen, reopen);
                                }));
        menu.button(
                49,
                Icons.of(Material.NAUTILUS_SHELL, msg.get("social.profile.btn_talk"), List.of()),
                e -> talk.accept(viewer, target));
        menu.button(
                50,
                Icons.of(
                        Material.WRITABLE_BOOK, msg.get("social.profile.btn_guestbook"), List.of()),
                e -> writeGuestbook(viewer, target, reopen));
        menu.button(
                53,
                Icons.of(
                        Material.BARRIER,
                        msg.get("social.profile.btn_block"),
                        List.of(msg.get("social.profile.btn_block_tip"))),
                e ->
                        menu.afterClick(
                                viewer,
                                () -> {
                                    viewer.closeInventory();
                                    friends.confirm(viewer, target, true, reopen);
                                }));
    }

    private void editIntro(Player viewer, String current, Runnable reopen) {
        MessageService msg = social.api().messages();
        int max = social.balance().introMax();
        social.api()
                .dialogs()
                .input(
                        viewer,
                        msg.get("social.profile.intro_title"),
                        List.of(msg.get("social.profile.intro_body", Social.text("max", max))),
                        msg.get("social.profile.intro_label"),
                        current,
                        max,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        text ->
                                social.then(
                                        viewer,
                                        store.setIntro(viewer.getUniqueId(), clean(text, max)),
                                        v -> {
                                            social.send(viewer, "social.profile.intro_saved");
                                            reopen.run();
                                        }));
    }

    private void writeGuestbook(Player viewer, PlayerRef owner, Runnable reopen) {
        MessageService msg = social.api().messages();
        int max = social.balance().guestbookMax();
        social.api()
                .dialogs()
                .input(
                        viewer,
                        msg.get("social.profile.guestbook_title"),
                        List.of(
                                msg.get(
                                        "social.profile.guestbook_body",
                                        Social.name(owner.name()),
                                        Social.text("max", max))),
                        msg.get("social.profile.guestbook_label"),
                        "",
                        max,
                        false,
                        msg.get("social.ok"),
                        msg.get("social.cancel"),
                        text -> {
                            String body = clean(text, max);
                            if (body.isEmpty()) {
                                reopen.run();
                                return;
                            }
                            social.then(
                                    viewer,
                                    store.writeGuestbook(
                                            owner.uuid(),
                                            viewer.getUniqueId(),
                                            body,
                                            social.api().time().gameDay()),
                                    ok -> {
                                        social.send(
                                                viewer,
                                                ok
                                                        ? "social.profile.guestbook_saved"
                                                        : "social.profile.guestbook_already",
                                                Social.name(owner.name()));
                                        reopen.run();
                                    });
                        });
    }

    /** One line, trimmed to {@code max} characters. */
    public static String clean(String text, int max) {
        String one = text.replace('\n', ' ').replace('\r', ' ').strip();
        return one.codePointCount(0, one.length()) > max
                ? one.substring(0, one.offsetByCodePoints(0, max))
                : one;
    }
}
