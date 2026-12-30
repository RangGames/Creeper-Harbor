package wiki.creeper.harbor.core.command;

import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.HelpBook;
import wiki.creeper.harbor.common.content.type.HelpBook.Entry;
import wiki.creeper.harbor.common.content.type.HelpBook.Section;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;

/** Browse live help.yml without losing the current page in chat. */
final class HelpMenu {
    private static final int PAGE_SIZE = 10;
    private static final Set<String> CONFIRM =
            Set.of(
                    "방류", "던전 나가기", "부두 나가기", "던전 입장", "출항", "로비", "부두 이동", "잠금", "선박", "노틸러스",
                    "튜토리얼 끄기");

    private final HarborApi api;
    private final MessageService messages;
    private final Player player;
    private final Predicate<String> permitted;

    HelpMenu(
            HarborApi api,
            Player player,
            CommandSourceStack source,
            CommandNode<CommandSourceStack> root) {
        this.api = api;
        this.player = player;
        messages = api.messages();
        permitted =
                name -> {
                    var node = root.getChild(name);
                    return node != null && node.canUse(source);
                };
    }

    static List<Section> visible(HelpBook book, Predicate<String> allowed) {
        return book.sections().stream()
                .map(
                        section ->
                                new Section(
                                        section.title(),
                                        section.entries().stream()
                                                .filter(entry -> allowed.test(entry.root()))
                                                .toList()))
                .filter(section -> !section.entries().isEmpty())
                .toList();
    }

    private List<Section> sections() {
        return visible(api.content().snapshot().single(HelpBook.TYPE), permitted);
    }

    private static Component description(Entry entry) {
        return MiniMessage.miniMessage().deserialize(ClickHints.template(entry.text()));
    }

    private static String normalize(String value) {
        return value.replace(" ", "").toLowerCase(Locale.ROOT);
    }

    static List<Entry> search(List<Section> sections, String query) {
        String term = normalize(query.strip());
        String key = term.startsWith("/") ? term.substring(1) : term;
        if (key.isEmpty()) return List.of();
        record Match(Entry entry, int rank) {}
        return sections.stream()
                .flatMap(section -> section.entries().stream())
                .distinct()
                .map(e -> new Match(e, rank(e, key)))
                .filter(m -> m.rank() >= 0)
                .sorted(Comparator.comparingInt(Match::rank))
                .map(Match::entry)
                .toList();
    }

    private static int rank(Entry entry, String key) {
        String command = normalize(entry.clickText().strip().substring(1));
        if (command.equals(key)) return 0;
        if (command.startsWith(key)) return 1;
        if (normalize(entry.command()).contains(key)) return 2;
        String details = PlainTextComponentSerializer.plainText().serialize(description(entry));
        return normalize(details).contains(key) ? 3 : -1;
    }

    void home(int requested) {
        var page = DialogPage.of(sections(), requested, PAGE_SIZE);
        var menu = new DialogMenu(api, player);
        menu.add(messages.get("guide_menu.title"), () -> player.performCommand("가이드"));
        for (var category : page.items()) {
            var title = MiniMessage.miniMessage().deserialize(category.title());
            menu.add(
                    title,
                    messages.get(
                            "help_menu.count",
                            Placeholder.unparsed(
                                    "count", Integer.toString(category.entries().size()))),
                    () -> list(category.entries(), title, 0, () -> home(page.index())));
        }
        page.navigation(menu, messages, this::home);
        if (!page.items().isEmpty())
            menu.add(messages.get("help_menu.search"), () -> find("", page.index()));
        menu.add(messages.get("dialog_menu.close"), () -> {});
        menu.show(
                page.title(messages, messages.get("help_menu.title")),
                List.of(
                        messages.get(
                                page.items().isEmpty() ? "help.empty" : "help_menu.categories")),
                2);
    }

    private void find(String initial, int parent) {
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        messages.get("help_menu.search"),
                        List.of(messages.get("help_menu.search_tip")),
                        messages.get("help_menu.keyword"),
                        initial,
                        32,
                        false,
                        messages.get("help_menu.find"),
                        messages.get("dialog_menu.cancel"),
                        value -> {
                            if (value.isBlank()
                                    || value.length() > 32
                                    || value.chars().anyMatch(Character::isISOControl)) {
                                home(parent);
                                return;
                            }
                            list(
                                    search(sections(), value),
                                    messages.get(
                                            "help_menu.results",
                                            Placeholder.unparsed("query", value)),
                                    0,
                                    () -> find(value, parent));
                        },
                        () -> home(parent));
    }

    private void list(List<Entry> rows, Component title, int requested, Runnable back) {
        var allowed = rows.stream().filter(e -> permitted.test(e.root())).toList();
        var page = DialogPage.of(allowed, requested, PAGE_SIZE);
        var menu = new DialogMenu(api, player);
        Runnable reopen = () -> list(rows, title, page.index(), back);
        for (Entry entry : page.items()) {
            menu.add(Component.text(label(entry)), description(entry), () -> select(entry, reopen));
        }
        page.navigation(menu, messages, n -> list(rows, title, n, back));
        menu.add(messages.get("help_menu.search"), () -> find("", 0));
        menu.add(messages.get("dialog_menu.back"), back);
        menu.show(
                page.title(messages, title),
                List.of(
                        messages.get(
                                page.items().isEmpty()
                                        ? "help_menu.no_matches"
                                        : "help_menu.open_tip")),
                2);
    }

    private void select(Entry entry, Runnable back) {
        var shortcut = shortcut(entry);
        if (shortcut.isPresent()) {
            execute(entry, shortcut.get());
            return;
        }
        if (!entry.run()) {
            input(entry, back, "", false);
            return;
        }
        if (CONFIRM.contains(entry.command())) {
            api.dialogs()
                    .afterRegistration()
                    .confirm(
                            player,
                            messages.get("help_menu.confirm"),
                            List.of(Component.text(entry.clickText()), description(entry)),
                            messages.get("help_menu.run"),
                            messages.get("dialog_menu.cancel"),
                            yes -> {
                                if (yes) execute(entry, entry.command());
                                else back.run();
                            });
            return;
        }
        execute(entry, entry.command());
    }

    static String label(Entry entry) {
        return !entry.run() && shortcut(entry).isPresent()
                ? entry.clickText().strip()
                : "/" + entry.command();
    }

    static Optional<String> shortcut(Entry entry) {
        // Enter the command's own picker and bind destructive choices to the current roster.
        return switch (entry.command()) {
            case "파티 나가기" -> Optional.of("파티 메뉴 나가기");
            case "파티 해산" -> Optional.of("파티 메뉴 해산");
            case "파티 만들기" -> Optional.of("파티");
            default ->
                    switch (entry.clickText().strip()) {
                        case "/직업 정보" -> Optional.of("직업 목록");
                        case "/파티 초대",
                                "/인기",
                                "/칭찬",
                                "/스킬 검색",
                                "/스킬 투자",
                                "/보스 정보",
                                "/보스 기록",
                                "/선물",
                                "/닉네임" ->
                                Optional.of(entry.clickText().strip().substring(1));
                        default -> Optional.empty();
                    };
        };
    }

    static Optional<String> command(Entry entry, String value) {
        // The root and all fixed arguments come from help.yml, never from the text field.
        String arg = value.strip();
        String prefix = entry.clickText().substring(1);
        if (entry.run()
                || arg.isEmpty()
                || value.chars().anyMatch(Character::isISOControl)
                || !prefix.endsWith(" ")
                || prefix.length() + arg.length() > 256) return Optional.empty();
        return Optional.of(prefix + arg);
    }

    private void input(Entry entry, Runnable back, String initial, boolean retry) {
        var syntax = Component.text("/" + entry.command());
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        syntax,
                        retry
                                ? List.of(description(entry), messages.get("help_menu.invalid"))
                                : List.of(description(entry)),
                        messages.get("help_menu.arguments"),
                        initial,
                        Math.max(1, 257 - entry.clickText().length()),
                        false,
                        messages.get("help_menu.run"),
                        messages.get("dialog_menu.cancel"),
                        value -> {
                            var result = command(entry, value);
                            if (result.isEmpty()) {
                                input(entry, back, "", true);
                                return;
                            }
                            execute(entry, result.get());
                        },
                        back);
    }

    private void execute(Entry entry, String line) {
        if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return;
        if (line.chars().anyMatch(Character::isISOControl)
                || sections().stream().noneMatch(section -> section.entries().contains(entry))) {
            home(0);
            return;
        }
        switch (line) {
            case "출항" -> api.proxy().requestDepart(player.getUniqueId());
            case "로비" -> {
                var _ = api.proxy().requestLobby(player.getUniqueId(), "help");
            }
            default -> player.performCommand(line);
        }
    }
}
