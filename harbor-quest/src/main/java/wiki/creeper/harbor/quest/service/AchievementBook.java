package wiki.creeper.harbor.quest.service;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.InventoryText;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.InventoryPage;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;

/** Searchable companion to the native advancement trees. Reading never mutates a player's state. */
public record AchievementBook(QuestEngine engine, AchievementManager manager) {
    private static final int SIZE = 5;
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
                                                                    AchievementSearch.ALL,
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

    static String fitScope(String scope, Component fixed) {
        String frame = PlainTextComponentSerializer.plainText().serialize(fixed);
        var face = InventoryText.Face.COMPACT;
        return InventoryText.fit(
                face, scope, (int) (InventoryText.TITLE_WIDTH - face.width(frame)));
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
        String scope =
                query.overview()
                        ? earned(index.def.achievements(), done) + "/" + index.byId.size()
                        : query.query();
        var fixed =
                line(
                        "title",
                        Placeholder.unparsed("scope", ""),
                        number("page", page),
                        number("pages", pages));
        scope = fitScope(scope, fixed);
        var menu =
                new Menu(
                                line(
                                        "title",
                                        Placeholder.unparsed("scope", scope),
                                        number("page", page),
                                        number("pages", pages)),
                                6)
                        .design(InventoryPage.QUESTS);
        if (size == 0) {
            menu.button(18, MenuIcons.of(Material.PAPER, line("empty"), List.of()), null);
            menu.caption(19, plain("none"));
        }
        for (int i = (page - 1) * SIZE; i < Math.min(size, page * SIZE); i++) {
            int slot = i % SIZE * 9;
            if (query.overview()) {
                var tab = index.def.tabs().get(i);
                String label = index.tabs.getOrDefault(tab.id(), tab.title());
                var entries = index.byTab.getOrDefault(tab.id(), List.of());
                String progress = earned(entries, done) + "/" + entries.size();
                menu.caption(slot + 1, label);
                menu.caption(slot + 2, progress);
                menu.button(
                        slot,
                        icon(
                                tab.icon(),
                                tab.model(),
                                Component.text(label),
                                List.of(Component.text(progress), line("browse"))),
                        e -> menu.afterClick(player, () -> show(player, label)));
            } else row(menu, slot, hp, index, hits.get(i));
        }
        if (page > 1)
            button(
                    menu,
                    player,
                    45,
                    Material.ARROW,
                    "before",
                    () -> show(player, query.query() + " " + (page - 1) + "쪽"));
        if (page < pages)
            button(
                    menu,
                    player,
                    53,
                    Material.ARROW,
                    "after",
                    () -> show(player, query.query() + " " + (page + 1) + "쪽"));
        button(menu, player, 47, Material.BOOK, "home", () -> show(player, ""));
        button(
                menu,
                player,
                48,
                Material.PAPER,
                "all",
                () -> show(player, query.filtered(AchievementSearch.ALL).query()));
        button(
                menu,
                player,
                49,
                Material.EMERALD,
                "owned",
                () -> show(player, query.filtered(AchievementSearch.OWNED).query()));
        button(
                menu,
                player,
                50,
                Material.GUNPOWDER,
                "missing",
                () -> show(player, query.filtered(AchievementSearch.MISSING).query()));
        button(
                menu,
                player,
                51,
                Material.SPYGLASS,
                "search",
                () -> {
                    player.closeInventory();
                    engine.api
                            .dialogs()
                            .input(
                                    player,
                                    line("search"),
                                    List.of(line("help_search")),
                                    line("keyword"),
                                    "",
                                    48,
                                    false,
                                    line("search"),
                                    line("cancel"),
                                    v -> {
                                        if (v == null || v.isBlank()) show(player, text);
                                        else show(player, query.filter() + " " + v);
                                    });
                });
        menu.guide(GuideTopic.ACHIEVEMENTS).open(player);
        return 1;
    }

    private void button(
            Menu menu, Player player, int slot, Material type, String key, Runnable action) {
        menu.button(
                slot,
                MenuIcons.of(type, line(key), List.of()),
                e -> menu.afterClick(player, action));
    }

    private static ItemStack icon(
            String id, @Nullable String model, Component title, List<Component> lore) {
        Material material = Material.matchMaterial(id);
        var item =
                MenuIcons.of(
                        material != null && material.isItem() && !material.isAir()
                                ? material
                                : Material.PAPER,
                        title,
                        lore);
        if (model != null) ItemModels.apply(item, model);
        return item;
    }

    private String plain(String key) {
        return PlainTextComponentSerializer.plainText().serialize(line(key));
    }

    private void row(Menu menu, int slot, HarborPlayer hp, AchievementIndex index, Achievement a) {
        var data = hp.get(AchievementManager.COMPONENT);
        boolean done = data.isDone(a.id());
        if (!done && a.hidden()) {
            menu.caption(slot + 1, plain("hidden"));
            menu.caption(slot + 2, "?");
            menu.button(slot, MenuIcons.of(Material.PAPER, line("secret"), List.of()), null);
            return;
        }
        String label = index.names.getOrDefault(a.id(), a.title());
        menu.caption(slot + 1, label);
        var name = Placeholder.unparsed("name", label);
        var hint =
                line(
                        "hint",
                        Placeholder.unparsed("section", index.tabs.getOrDefault(a.tab(), "-")),
                        QualityStars.placeholder(
                                engine.api,
                                "condition",
                                index.descriptions.getOrDefault(a.id(), "")));
        Component title;
        if (done) {
            menu.caption(slot + 2, plain("complete"));
            title = line("finished", name);
        } else {
            int target = a.objective().count();
            int value =
                    switch (a.objective().type()) {
                        case "set" -> index.distinct(a.id(), data.done());
                        default ->
                                Math.max(data.count(a.id()), manager.gaugeValue(hp, a.objective()));
                    };

            int current = Math.min(value, target);
            String progress = current + "/" + target;
            menu.caption(
                    slot + 2,
                    progress.length() <= 6
                            ? progress
                            : (100L * current / Math.max(1, target)) + "%");
            title = line("pending", name, number("current", current), number("total", target));
        }
        menu.button(slot, icon(a.icon(), a.model(), title, List.of(hint)), null);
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
}
