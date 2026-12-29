package wiki.creeper.harbor.core.api.mail;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.mail.FriendPost.Contacts;

/** Composes a friend letter without turning either the name or the body into a command. */
record FriendLetterDialog(
        PostOffice post, HarborApi api, Player player, boolean archive, int inboxPage) {
    private static final int PAGE_SIZE = 8;

    private Component msg(String key, TagResolver... tags) {
        return api.messages().get("friend_mail_menu." + key, tags);
    }

    private static TagResolver number(String key, int value) {
        return Placeholder.unparsed(key, Integer.toString(value));
    }

    private Balance balance() {
        return api.content().snapshot().single(Balance.TYPE);
    }

    private DialogMenu menu() {
        return new DialogMenu(api, player, "harbor.economy.mail");
    }

    private void inbox() {
        if (player.isOnline()
                && player.hasPermission("harbor.economy.mail")
                && !api.players().frozen(player.getUniqueId()))
            post.letters(player, archive, inboxPage);
    }

    void open(@Nullable String name) {
        post.contacts(
                player,
                contacts -> {
                    if (name == null) choose(contacts, 0, "", null);
                    else resolve(contacts, name, 0, "");
                });
    }

    private void refresh(int page, String draft) {
        post.contacts(player, contacts -> choose(contacts, page, draft, null));
    }

    private void choose(
            Contacts contacts, int requested, String draft, @Nullable Component notice) {
        if (!post.canWrite(player)) return;
        int limit = FriendPost.dailyLimit(balance());
        int remaining = contacts.remaining(limit);
        var menu = menu();
        List<Component> body = new ArrayList<>();
        if (notice != null) body.add(notice);
        body.add(msg("quota", number("remaining", remaining), number("limit", limit)));
        body.add(msg(contacts.accepts() ? "receiving" : "muted"));
        var friends = contacts.friends();
        int pages = Math.max(1, Math.ceilDiv(friends.size(), PAGE_SIZE));
        int page = Math.clamp(requested, 0, pages - 1);
        if (remaining == 0) body.add(msg("tomorrow"));
        else {
            body.add(msg(friends.isEmpty() ? "empty" : "hint"));
            int first = page * PAGE_SIZE;
            for (var friend : friends.subList(first, Math.min(friends.size(), first + PAGE_SIZE))) {
                menu.add(Component.text(friend.name()), () -> compose(friend, page, draft, false));
            }
            if (pages > 1) body.add(msg("page", number("page", page + 1), number("pages", pages)));
            if (page > 0)
                menu.add(
                        api.messages().get("economy.mail.previous"),
                        () -> refresh(page - 1, draft));
            if (page + 1 < pages)
                menu.add(api.messages().get("economy.mail.next"), () -> refresh(page + 1, draft));
            menu.add(msg("manual"), () -> enterName(page, draft, false));
        }
        menu.add(msg("settings"), () -> settings(contacts.accepts(), page, draft));
        menu.add(api.messages().get("group.board.refresh"), () -> refresh(page, draft));
        menu.add(msg("back"), this::inbox);
        menu.show(api.messages().get("harbor_trade.hello"), body, 2);
    }

    private void enterName(int page, String draft, boolean retry) {
        if (!post.canWrite(player)) return;
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        msg("manual"),
                        List.of(msg(retry ? "unknown" : "name_hint")),
                        msg("name"),
                        "",
                        16,
                        false,
                        msg("find"),
                        msg("friends"),
                        name ->
                                post.contacts(
                                        player, contacts -> resolve(contacts, name, page, draft)),
                        () -> refresh(page, draft));
    }

    private void resolve(Contacts contacts, String name, int page, String draft) {
        if (contacts.remaining(FriendPost.dailyLimit(balance())) == 0) {
            choose(contacts, page, draft, null);
            return;
        }
        var found = contacts.named(name);
        if (found.isEmpty()) enterName(page, draft, true);
        else compose(found.get(), page, draft, false);
    }

    private Component recipient(PlayerRef target) {
        return msg("to", Placeholder.unparsed("name", target.name()));
    }

    private void compose(PlayerRef target, int page, String draft, boolean retry) {
        if (!post.canWrite(player)) return;
        int length = FriendPost.maxLength(balance());
        var help =
                retry
                        ? api.messages().get("harbor_trade.invalid", number("n", length))
                        : msg("body_tip", number("n", length));
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        msg("write"),
                        List.of(recipient(target), help),
                        msg("body"),
                        draft,
                        length,
                        true,
                        msg("preview"),
                        msg("friends"),
                        input -> {
                            if (!post.canWrite(player)) return;
                            String body = LetterText.normalize(input);
                            if (FriendPost.valid(body, FriendPost.maxLength(balance())))
                                confirm(target, page, body);
                            else compose(target, page, body, true);
                        },
                        () -> refresh(page, draft));
    }

    private void confirm(PlayerRef target, int page, String body) {
        menu().add(msg("send"), () -> send(target, page, body))
                .add(msg("edit"), () -> compose(target, page, body, false))
                .add(msg("change"), () -> refresh(page, body))
                .add(msg("cancel"), this::inbox)
                .show(
                        msg("preview"),
                        List.of(recipient(target), Component.text(body), msg("final")),
                        2);
    }

    private void send(PlayerRef target, int page, String body) {
        if (!post.canWrite(player)) return;
        var current = api.dialogs().reserve(player);
        post.greet(
                player,
                target.name(),
                body,
                target.uuid(),
                (ok, result) -> {
                    if (!current.getAsBoolean() || !post.canWrite(player)) {
                        player.sendMessage(result);
                        return;
                    }
                    var menu = menu();
                    if (ok) menu.add(msg("another"), () -> refresh(0, ""));
                    else {
                        menu.add(msg("edit"), () -> compose(target, page, body, false));
                        menu.add(msg("change"), () -> refresh(page, body));
                    }
                    menu.add(msg("back"), this::inbox);
                    menu.show(msg("write"), List.of(result), 2);
                });
    }

    private void settings(boolean accepts, int page, String draft) {
        if (!post.canWrite(player)) return;
        menu().add(
                        msg(accepts ? "deny" : "allow"),
                        () -> {
                            if (!post.canWrite(player)) return;
                            var current = api.dialogs().reserve(player);
                            post.receive(
                                    player,
                                    !accepts,
                                    result -> {
                                        if (current.getAsBoolean() && post.canWrite(player)) {
                                            post.contacts(
                                                    player,
                                                    contacts ->
                                                            choose(contacts, page, draft, result));
                                        } else player.sendMessage(result);
                                    });
                        })
                .add(msg("friends"), () -> refresh(page, draft))
                .show(
                        msg("settings"),
                        List.of(msg(accepts ? "receiving" : "muted"), msg("official")),
                        2);
    }
}
