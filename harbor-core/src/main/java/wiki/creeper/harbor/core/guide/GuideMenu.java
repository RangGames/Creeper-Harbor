package wiki.creeper.harbor.core.guide;

import java.util.List;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideBook;
import wiki.creeper.harbor.common.content.type.GuideBook.Entry;
import wiki.creeper.harbor.common.content.type.GuideBook.Section;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.FlagService.Scope;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;

/** Browsing is always player-initiated. Keep navigation on the same content snapshot. */
final class GuideMenu {
    private static final int PAGE_SIZE = 8;
    private static final int QUERY_LIMIT = 32;
    private final HarborApi api;
    private final Player player;
    private final MessageService messages;
    private final GuideBook book;
    private final Executor main;

    GuideMenu(HarborApi api, Player player, Executor main) {
        this.api = api;
        this.player = player;
        this.messages = api.messages();
        this.book = api.content().snapshot().single(GuideBook.TYPE);
        this.main = main;
    }

    void open(String query) {
        if (query.isEmpty()) {
            home(0);
        } else if (query.equals("설정") || query.equals("첫 안내 설정")) {
            settings(0);
        } else if (query.equals("검색")) {
            search("", 0);
        } else if (query.startsWith("검색 ")) {
            results(query.substring(3).strip(), 0);
        } else if (valid(query)) {
            book.exact(query)
                    .ifPresentOrElse(
                            entry -> player.sendMessage(GuideService.link(messages, entry)),
                            () -> results(query, 0));
        } else home(0);
    }

    private Component label(String key) {
        return messages.get("guide_menu." + key);
    }

    private void close(DialogMenu menu) {
        menu.add(messages.get("dialog_menu.close"), () -> {});
    }

    private void home(int requested) {
        var page = DialogPage.of(book.sections(), requested, PAGE_SIZE);
        var menu = new DialogMenu(api, player);
        for (var group : page.items()) {
            var names = group.entries().stream().map(Entry::name).toList();
            menu.add(
                    Component.text(group.title()),
                    Component.text(String.join(" · ", names)),
                    () -> section(group, 0, page.index()));
        }
        page.navigation(menu, messages, this::home);
        menu.add(label("search"), () -> search("", page.index()));
        menu.add(label("settings"), () -> settings(page.index()));
        menu.add(messages.get("help_menu.title"), () -> player.performCommand("도움말"));
        close(menu);
        menu.show(page.title(messages, label("title")), List.of(label("home")), 2);
    }

    private void section(Section section, int requested, int parent) {
        list(
                section.entries(),
                requested,
                Component.text(section.title(), NamedTextColor.GOLD),
                label("all"),
                () -> home(parent));
    }

    private static boolean valid(String query) {
        return !query.isBlank()
                && query.length() <= QUERY_LIMIT
                && query.chars().noneMatch(Character::isISOControl);
    }

    private void search(String initial, int parent) {
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        label("search"),
                        List.of(label("search_tip")),
                        messages.get("help_menu.keyword"),
                        initial,
                        QUERY_LIMIT,
                        false,
                        messages.get("help_menu.find"),
                        messages.get("dialog_menu.cancel"),
                        value -> results(value.strip(), parent),
                        () -> home(parent));
    }

    private void results(String query, int parent) {
        if (!valid(query)) {
            search("", parent);
            return;
        }
        list(
                book.search(query),
                0,
                messages.get("help_menu.results", Placeholder.unparsed("query", query)),
                label("search"),
                () -> search(query, parent));
    }

    private void list(
            List<Entry> entries,
            int requested,
            Component title,
            Component backLabel,
            Runnable back) {
        var page = DialogPage.of(entries, requested, PAGE_SIZE);
        var menu = new DialogMenu(api, player);
        for (var entry : page.items()) {
            var link = GuideService.link(messages, entry);
            menu.add(
                    Component.text(entry.name()).clickEvent(link.clickEvent()),
                    GuideService.destination(entry),
                    () -> player.sendMessage(link));
        }
        page.navigation(menu, messages, index -> list(entries, index, title, backLabel, back));
        menu.add(backLabel, back);
        close(menu);
        menu.show(
                page.title(messages, title),
                List.of(label(entries.isEmpty() ? "empty" : "pick")),
                2);
    }

    private void settings(int parent) {
        boolean muted = api.flags().hasPlayer(player.getUniqueId(), GuideService.MUTED);
        var menu = new DialogMenu(api, player);
        menu.add(label(muted ? "enable" : "disable"), () -> change(!muted, parent));
        menu.add(label("all"), () -> home(parent));
        menu.show(
                label("settings"),
                List.of(
                        label(muted ? "settings_off" : "settings_on"),
                        label("settings_tip"),
                        label("settings_manual")),
                2);
    }

    private void change(boolean mute, int parent) {
        var id = player.getUniqueId();
        var active = api.dialogs().reserve(player);
        var save =
                mute
                        ? api.flags().setPlayer(id, Scope.PERM, GuideService.MUTED)
                        : api.flags().unsetPlayer(id, GuideService.MUTED);
        var _ =
                save.whenCompleteAsync(
                        (_, failure) -> {
                            if (!active.getAsBoolean()) return;
                            if (failure != null) messages.send(player, "guide_menu.save_error");
                            settings(parent);
                        },
                        main);
    }
}
