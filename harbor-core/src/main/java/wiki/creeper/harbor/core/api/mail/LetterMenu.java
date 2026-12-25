package wiki.creeper.harbor.core.api.mail;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;

final class LetterMenu {
    private final PostOffice post;
    private final HarborApi api;

    LetterMenu(PostOffice post, HarborApi api) {
        this.post = post;
        this.api = api;
    }

    private Component text(String key) {
        return api.messages().get("economy.mail." + key);
    }

    void show(Player p, List<PostOffice.Letter> rows, boolean archive, int page) {
        Menu menu =
                new Menu(
                        text(archive ? "archive" : "letters")
                                .append(Component.text(" · " + (page + 1))),
                        6);
        menu.band(0).band(5);
        if (archive) menu.caption(98, "archive");
        if (rows.isEmpty()) menu.caption(97, "empty");
        if (post.friendMailEnabled()) addFriendMail(menu, p);
        menu.button(1, MailMenu.named(Material.CHEST, text("gifts"), List.of()), e -> post.open(p));
        menu.button(
                4,
                MailMenu.named(Material.WRITABLE_BOOK, text("letters"), List.of()),
                e -> post.letters(p, false, 0));
        menu.button(
                7,
                MailMenu.named(Material.BOOKSHELF, text("archive"), List.of()),
                e -> post.letters(p, true, 0));
        if (rows.isEmpty())
            menu.button(
                    22,
                    MailMenu.named(
                            Material.FEATHER,
                            text(archive ? "no_archive" : "no_letters"),
                            List.of()),
                    null);
        for (int i = 0; i < Math.min(28, rows.size()); i++) {
            var letter = rows.get(i);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text(PostOffice.date(api, letter.date()), NamedTextColor.GRAY));
            lore.add(Component.text(LetterText.preview(letter.body()), NamedTextColor.WHITE));
            Instant expiry = letter.expires();
            if (!letter.kind().equals("letter")) {
                if (letter.state().equals("CLAIMED")) lore.add(text("collected"));
                else if (expiry != null && !expiry.isAfter(api.time().now().toInstant()))
                    lore.add(text("expired"));
                else {
                    lore.add(text("attached"));
                    if (expiry != null)
                        lore.add(
                                api.messages()
                                        .get(
                                                "economy.mail.expiry",
                                                Placeholder.unparsed(
                                                        "time", PostOffice.date(api, expiry))));
                }
            }
            lore.add(text("open_book"));
            menu.button(
                    MenuGrid.slot(i, rows.size(), 1, 4, 7),
                    MailMenu.named(
                            archive ? Material.BOOK : Material.WRITTEN_BOOK,
                            api.messages()
                                    .get(
                                            "economy.mail.by",
                                            Placeholder.unparsed("sender", letter.sender())),
                            lore),
                    e -> menu.afterClick(p, () -> book(p, letter, archive)));
        }
        if (page > 0)
            menu.button(
                    45,
                    MailMenu.named(Material.ARROW, text("previous"), List.of()),
                    e -> post.letters(p, archive, page - 1));
        if (rows.size() > 28)
            menu.button(
                    53,
                    MailMenu.named(Material.ARROW, text("next"), List.of()),
                    e -> post.letters(p, archive, page + 1));
        if (!archive && !rows.isEmpty())
            menu.button(
                    49,
                    MailMenu.named(Material.INK_SAC, text("read_all"), List.of(text("read_hint"))),
                    e -> post.mark(p, 0));
        menu.open(p);
    }

    private void addFriendMail(Menu menu, Player p) {
        menu.button(
                47,
                MailMenu.named(
                        Material.FEATHER,
                        api.messages().get("harbor_trade.hello"),
                        List.of(
                                api.messages().get("harbor_trade.friend_help"),
                                api.messages().get("harbor_trade.friend_opt"))),
                e ->
                        menu.afterClick(
                                p,
                                () -> {
                                    if (!post.friendMailEnabled()) return;
                                    p.closeInventory();
                                    p.sendMessage(
                                            api.messages()
                                                    .get("harbor_trade.friend_help")
                                                    .clickEvent(
                                                            ClickEvent.suggestCommand("/우편함 안부 ")));
                                    api.messages().send(p, "harbor_trade.friend_opt");
                                }));
    }

    private void book(Player p, PostOffice.Letter letter, boolean archive) {
        List<Component> pages = new ArrayList<>();
        var parts = LetterText.pages(letter.body());
        for (int i = 0; i < parts.size(); i++) {
            Component page =
                    Component.text(letter.sender() + "\n", NamedTextColor.DARK_BLUE)
                            .append(
                                    Component.text(
                                            PostOffice.date(api, letter.date())
                                                            .replaceFirst("^..", "")
                                                    + "\n\n",
                                            NamedTextColor.DARK_GRAY))
                            .append(Component.text(parts.get(i), NamedTextColor.BLACK));
            if (i == parts.size() - 1) {
                page = page.append(Component.newline()).append(Component.newline());
                if (!archive)
                    page =
                            page.append(
                                            text("read")
                                                    .clickEvent(
                                                            CommandClicks.run(
                                                                    "/우편함 읽기 " + letter.id())))
                                    .append(Component.space());
                page =
                        page.append(
                                text("back")
                                        .clickEvent(
                                                CommandClicks.run(
                                                        archive ? "/우편함 보관함" : "/우편함 편지")));
            }
            pages.add(page);
        }
        p.closeInventory();
        p.openBook(Book.book(text("letters"), Component.text(letter.sender()), pages));
    }
}
