package wiki.creeper.harbor.quest.service;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;

/** Searchable companion to the native advancement trees. Reading never mutates a player's state. */
public record AchievementBook(QuestEngine engine, AchievementManager manager) {
    private static final int SIZE = 7;
    private static final String KEY = "quest.achievement.";

    public void register(Commands commands) {
        commands.register(
                Commands.literal("업적")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission("harbor.quest"))
                        .executes(c -> show((Player) c.getSource().getSender(), ""))
                        .then(
                                Commands.argument("query", StringArgumentType.greedyString())
                                        .suggests(
                                                (c, b) -> {
                                                    String input = b.getRemaining();
                                                    for (String filter :
                                                            List.of(
                                                                    "",
                                                                    AchievementSearch.MISSING,
                                                                    AchievementSearch.OWNED)) {
                                                        if (!filter.isEmpty()
                                                                && filter.startsWith(input))
                                                            b.suggest(filter);
                                                        for (String title :
                                                                manager.index().tabs.values()) {
                                                            String suggestion =
                                                                    filter.isEmpty()
                                                                            ? title
                                                                            : filter + " " + title;
                                                            if (suggestion.startsWith(input))
                                                                b.suggest(suggestion);
                                                        }
                                                    }
                                                    return b.buildFuture();
                                                })
                                        .executes(
                                                c ->
                                                        show(
                                                                (Player) c.getSource().getSender(),
                                                                StringArgumentType.getString(
                                                                        c, "query"))))
                        .build());
    }

    private int show(Player player, String text) {
        var hp = engine.api.players().get(player.getUniqueId()).orElse(null);
        if (hp == null) {
            player.sendMessage(line("waiting"));
            return 0;
        }
        AchievementIndex index = manager.index();
        var query = AchievementSearch.parse(text);
        var done = hp.get(AchievementManager.COMPONENT).done();
        var hits = query.overview() ? List.<Achievement>of() : query.find(index, done);
        int size = query.overview() ? index.def.tabs().size() : hits.size();
        int pages = Math.max(1, (size + SIZE - 1) / SIZE);
        int page = Math.min(query.page(), pages);
        if (query.overview()) {
            player.sendMessage(
                    line(
                            "overview",
                            number("earned", earned(index.def.achievements(), done)),
                            number("total", index.byId.size())));
            player.sendMessage(line("help"));
        } else {
            player.sendMessage(
                    line(
                            "results",
                            Placeholder.unparsed("query", query.query()),
                            number("size", size)));
            if (size == 0) player.sendMessage(line("empty"));
        }
        for (int i = (page - 1) * SIZE; i < Math.min(size, page * SIZE); i++) {
            if (query.overview()) {
                var tab = index.def.tabs().get(i);
                String label =
                        index.tabs.getOrDefault(
                                tab.id(),
                                net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                                        .stripTags(tab.title()));
                var entries = index.byTab.getOrDefault(tab.id(), List.of());
                player.sendMessage(
                        line(
                                        "category",
                                        Placeholder.unparsed("name", label),
                                        number("earned", earned(entries, done)),
                                        number("total", entries.size()))
                                .clickEvent(ClickEvent.runCommand("/업적 " + label)));
            } else player.sendMessage(row(hp, index, hits.get(i)));
        }
        Component footer = Component.empty();
        if (page > 1) footer = footer.append(link("before", query.command(page - 1)));
        footer = footer.append(line("pages", number("page", page), number("pages", pages)));
        if (page < pages) footer = footer.append(link("after", query.command(page + 1)));
        if (!query.overview()) footer = footer.append(link("home", "/업적"));
        String suffix = query.query().substring(query.filter().length()).strip();
        if (!suffix.isEmpty()) suffix = " " + suffix;
        if (!query.filter().equals(AchievementSearch.MISSING))
            footer = footer.append(link("missing", "/업적 미달성" + suffix));
        if (!query.filter().equals(AchievementSearch.OWNED))
            footer = footer.append(link("owned", "/업적 달성" + suffix));
        player.sendMessage(footer);
        return 1;
    }

    private Component row(HarborPlayer hp, AchievementIndex index, Achievement a) {
        var data = hp.get(AchievementManager.COMPONENT);
        boolean done = data.isDone(a.id());
        if (!done && a.hidden()) return line("secret");
        var name =
                Placeholder.unparsed(
                        "name",
                        index.names.getOrDefault(
                                a.id(),
                                net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                                        .stripTags(a.title())));
        var hint =
                line(
                        "hint",
                        Placeholder.unparsed("section", index.tabs.getOrDefault(a.tab(), "-")),
                        Placeholder.unparsed(
                                "condition", index.descriptions.getOrDefault(a.id(), "")));
        if (done) return line("finished", name).hoverEvent(hint);
        int target = a.objective().count();
        int value =
                switch (a.objective().type()) {
                    case "set" -> index.distinct(a.id(), data.done());
                    default -> Math.max(data.count(a.id()), manager.gaugeValue(hp, a.objective()));
                };
        return line(
                        "pending",
                        name,
                        number("current", Math.min(value, target)),
                        number("total", target))
                .hoverEvent(hint);
    }

    private static long earned(List<Achievement> entries, Set<String> done) {
        return entries.stream().filter(a -> done.contains(a.id())).count();
    }

    private static TagResolver number(String key, long value) {
        return Placeholder.unparsed(key, Long.toString(value));
    }

    private Component line(String key, TagResolver... args) {
        return engine.api.messages().get(KEY + key, args);
    }

    private Component link(String key, String command) {
        return line(key).clickEvent(ClickEvent.runCommand(command));
    }
}
