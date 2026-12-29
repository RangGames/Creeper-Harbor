package wiki.creeper.harbor.social.friend;

import static wiki.creeper.harbor.social.Social.name;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialPage;
import wiki.creeper.harbor.social.SocialPrompt;
import wiki.creeper.harbor.social.friend.FriendStore.Entry;

/** The first friend inventory is unchanged. Every list here is read afresh when revisited. */
final class FriendDialogs {
    private enum ListType {
        REQUESTS("social.friend.requests_title", "social.friend.no_requests"),
        BLOCKED("social.friend.blocked_title", "social.friend.no_blocked"),
        REMOVE("social.friend.remove_title", "social.friend.menu_empty");

        final String title;
        final String empty;

        ListType(String title, String empty) {
            this.title = title;
            this.empty = empty;
        }
    }

    private final Social social;
    private final FriendService friends;
    private final MessageService msg;

    FriendDialogs(Social social, FriendService friends) {
        this.social = social;
        this.friends = friends;
        msg = social.api().messages();
    }

    private Runnable home(Player p) {
        return () -> p.performCommand("친구");
    }

    void open(Player p, String action) {
        var prompt = new SocialPrompt(social, p);
        if (!prompt.available()) return;
        switch (action) {
            case "추가", "차단" -> {
                boolean block = action.equals("차단");
                prompt.name(
                        msg.get(block ? "social.profile.block_title" : "social.friend.add_title"),
                        msg.get(block ? "social_menu.block_tip" : "social.friend.add_body"),
                        target -> friends.confirm(p, target, block, () -> open(p, action)),
                        home(p));
            }
            case "코드" -> code(prompt);
            case "수락", "거절", "받은신청" -> entries(prompt, ListType.REQUESTS, 0, null);
            case "차단해제" -> entries(prompt, ListType.BLOCKED, 0, null);
            case "삭제" -> entries(prompt, ListType.REMOVE, 0, null);
            default -> home(p).run();
        }
    }

    private void code(SocialPrompt prompt) {
        Player p = prompt.player();
        prompt.read(
                friends.store().code(p.getUniqueId()),
                code -> {
                    var copy = Component.text(code).clickEvent(ClickEvent.copyToClipboard(code));
                    prompt.code(
                            msg.get("social.friend.code_title"),
                            msg.get("social_menu.my_code", Placeholder.component("code", copy)),
                            friends.store()::byCode,
                            target -> friends.confirm(p, target, false, () -> code(prompt)),
                            home(p));
                });
    }

    private static Entry entry(FriendStore.Friend friend) {
        return new Entry(new PlayerRef(friend.uuid(), friend.name()), friend.since());
    }

    void remove(Player p, FriendStore.Friend friend) {
        var prompt = new SocialPrompt(social, p);
        confirmEntry(prompt, ListType.REMOVE, entry(friend), 0);
    }

    private void entries(
            SocialPrompt prompt, ListType type, int requested, @Nullable Component result) {
        if (!prompt.available()) return;
        var p = prompt.player();
        var id = p.getUniqueId();
        var store = friends.store();
        CompletableFuture<List<Entry>> lookup =
                switch (type) {
                    case REQUESTS -> store.incoming(id);
                    case BLOCKED -> store.blocked(id);
                    case REMOVE ->
                            store.friends(id)
                                    .thenApply(
                                            rows ->
                                                    rows.stream()
                                                            .map(FriendDialogs::entry)
                                                            .toList());
                };
        prompt.read(
                lookup,
                list -> {
                    var menu = prompt.menu();
                    var body = new ArrayList<Component>();
                    if (result != null) body.add(result);
                    body.add(msg.get(list.isEmpty() ? type.empty : "social_menu.choose_friend"));
                    var page = SocialPage.of(list.size(), requested);
                    for (var entry : list.subList(page.first(), page.end())) {
                        menu.add(
                                Component.text(entry.player().name()),
                                () -> confirmEntry(prompt, type, entry, page.number()));
                    }
                    page.controls(menu, msg, body, n -> entries(prompt, type, n, null));
                    if (type == ListType.BLOCKED)
                        menu.add(msg.get("social_menu.block"), () -> open(p, "차단"));
                    menu.add(
                            msg.get("group.board.refresh"),
                            () -> entries(prompt, type, page.number(), null));
                    menu.add(msg.get("social_menu.back"), home(p));
                    menu.show(msg.get(type.title), body, 2);
                });
    }

    private Consumer<Component> feedback(SocialPrompt prompt, ListType type, int page) {
        var current = social.api().dialogs().reserve(prompt.player());
        return result -> {
            if (current.getAsBoolean()) entries(prompt, type, page, result);
            else if (prompt.available()) prompt.player().sendMessage(result);
        };
    }

    private void confirmEntry(SocialPrompt prompt, ListType type, Entry entry, int page) {
        var p = prompt.player();
        var target = entry.player();
        var who = name(target.name());
        var stamp = entry.createdAt();
        var title = msg.get(type.title);
        Runnable back = () -> entries(prompt, type, page, null);
        switch (type) {
            case REQUESTS ->
                    prompt.menu()
                            .add(
                                    msg.get("social_menu.accept"),
                                    () ->
                                            friends.accept(
                                                    p, target, stamp, feedback(prompt, type, page)))
                            .add(
                                    msg.get("social_menu.deny"),
                                    () ->
                                            friends.deny(
                                                    p, target, stamp, feedback(prompt, type, page)))
                            .add(msg.get("social_menu.inbox"), back)
                            .add(msg.get("social_menu.back"), home(p))
                            .show(title, List.of(msg.get("social_menu.request", who)), 2);
            case BLOCKED ->
                    prompt.confirm(
                            title,
                            List.of(msg.get("social_menu.unblock_confirm", who)),
                            msg.get("social_menu.unblock"),
                            () -> friends.unblock(p, target, stamp, feedback(prompt, type, page)),
                            back);
            case REMOVE ->
                    prompt.confirm(
                            title,
                            List.of(msg.get("social.friend.remove_body", who)),
                            msg.get("social.friend.choice_remove"),
                            () -> friends.remove(p, target, stamp, feedback(prompt, type, page)),
                            back);
        }
    }
}
