package wiki.creeper.harbor.economy.service;

import java.util.*;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.economy.content.RecipeDef;

/** The player's usable pantry is frozen for a menu session and rechecked by Kitchen. */
final class KitchenShelf {
    private final Kitchen kitchen;
    private final Player player;
    private final CookOrder.Book book;
    private final Map<RecipeDef, List<CraftMath.Need>> missing = new HashMap<>();
    private final Map<String, RecipeDef> dishes = new HashMap<>();
    private static final List<String> FILTERS = List.of("recommend", "ready", "almost", "level");
    private int filter;

    KitchenShelf(
            Kitchen kitchen,
            Player player,
            CookOrder.Book book,
            List<CraftMath.Slot> slots,
            List<RecipeDef> recipes) {
        this.kitchen = kitchen;
        this.player = player;
        this.book = book;
        for (var r : recipes) {
            dishes.put(r.id().name(), r);
            missing.put(
                    r,
                    CraftMath.missing(
                            kitchen.craft.needs(player.getUniqueId(), r),
                            slots,
                            kitchen.craft::fish));
        }
    }

    int shortage(RecipeDef r) {
        return missing.getOrDefault(r, List.of()).stream().mapToInt(CraftMath.Need::count).sum();
    }

    boolean hidden(RecipeDef r) {
        return r.unlock().flags().contains("gather/clam_soup")
                && !kitchen.api.flags().hasPlayer(player.getUniqueId(), "gather/clam_soup");
    }

    List<RecipeDef> shown(List<RecipeDef> recipes, Predicate<RecipeDef> eligible) {
        return switch (filter) {
            case 1 ->
                    recipes.stream()
                            .filter(eligible)
                            .filter(r -> book.knows(r.id().toString()) && shortage(r) == 0)
                            .toList();
            case 2 -> recipes.stream().filter(eligible).filter(r -> shortage(r) == 1).toList();
            case 3 -> recipes;
            default ->
                    recipes.stream()
                            .sorted(
                                    Comparator.comparingInt(
                                            r ->
                                                    eligible.test(r)
                                                            ? shortage(r) * 2
                                                                    + (book.knows(r.id().toString())
                                                                            ? 0
                                                                            : 1)
                                                            : Integer.MAX_VALUE))
                            .toList();
        };
    }

    void next() {
        filter = (filter + 1) % FILTERS.size();
    }

    private Component text(String key) {
        return kitchen.api.messages().get("inn_book." + key);
    }

    String label(String key) {
        return PlainTextComponentSerializer.plainText().serialize(text(key));
    }

    ItemStack filterIcon() {
        return MenuIcons.of(
                Material.HOPPER,
                text(FILTERS.get(filter)).color(NamedTextColor.GOLD),
                List.of(
                        text("filter"),
                        text(FILTERS.get((filter + 1) % FILTERS.size()))
                                .color(NamedTextColor.GREEN)));
    }

    List<Component> sources(RecipeDef.Ingredient ingredient) {
        var snap = kitchen.api.content().snapshot();
        if (ingredient instanceof RecipeDef.FishMatch match) {
            var lines = new ArrayList<Component>();
            for (var id : match.fishAny()) {
                kitchen.craft
                        .fish(id)
                        .ifPresent(
                                f -> {
                                    String region =
                                            snap.get(RegionDef.TYPE, f.region().id())
                                                    .map(RegionDef::name)
                                                    .orElseGet(
                                                            () ->
                                                                    ContentNames.plain(
                                                                            f.region().id()));
                                    var parts = new ArrayList<String>();
                                    parts.add(region);
                                    for (String t : f.time())
                                        if (kitchen.api.messages().has("inn_book." + t))
                                            parts.add(label(t));
                                    for (String w : f.weather())
                                        if (kitchen.api.messages().has("inn_book." + w))
                                            parts.add(label(w));
                                    String prefix =
                                            match.fishAny().size() > 1 ? f.name() + " · " : "";
                                    lines.add(
                                            Component.text(
                                                    "   " + prefix + String.join(" · ", parts),
                                                    NamedTextColor.DARK_AQUA));
                                });
            }
            return lines;
        }
        String source =
                ingredient instanceof RecipeDef.Item item
                        ? item.item().id().name()
                        : ((RecipeDef.Vanilla) ingredient).key().replace("minecraft:", "");
        String key = "gather.source." + source;
        return kitchen.api.messages().has(key)
                ? List.of(kitchen.api.messages().get(key))
                : List.of();
    }

    void explain(RecipeDef r) {
        var needs = missing.getOrDefault(r, List.of());
        if (needs.isEmpty()) player.sendMessage(text("water"));
        for (var need : needs) {
            kitchen.api
                    .messages()
                    .send(
                            player,
                            "inn_book.missing",
                            Placeholder.component(
                                    "ingredient", kitchen.craft.ingredientName(need.ingredient())),
                            Placeholder.unparsed("count", Integer.toString(need.count())));
            sources(need.ingredient()).forEach(player::sendMessage);
        }
    }

    void notebook(Runnable back) {
        var menu = new Menu(text("guide"), 4).detached();
        menu.band(0).band(3);
        int slot = 11;
        for (var page : TastingBook.PAGES) {
            var state = page.progress(book);
            var lore = new ArrayList<Component>();
            lore.add(text(page.split() == 0 ? "distinct" : "pair").color(NamedTextColor.YELLOW));
            int n = 0;
            for (String key : page.dishes()) {
                var r = dishes.get(key);
                var history = page.history(book, key);
                boolean cooked = history.count() > 0;
                String name =
                        r == null || hidden(r)
                                ? label("unknown")
                                : kitchen.craft
                                        .resultDef(r)
                                        .map(ItemDef::name)
                                        .orElseGet(() -> label("unknown"));
                if (page.split() > 0)
                    name = label(n < page.split() ? "soup" : "side") + " · " + name;
                lore.add(
                        QualityStars.decorate(
                                Component.text(
                                        (cooked ? "✔ " : "○ ")
                                                + name
                                                + (cooked ? " ★" + history.best() : ""),
                                        cooked ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                                QualityStars.enabled(kitchen.api)));
                n++;
            }
            if (state.count() == 2)
                lore.add(
                        QualityStars.decorate(
                                Component.text(
                                        (state.firstDay().isEmpty()
                                                        ? label("previous")
                                                        : state.firstDay())
                                                + " · ★"
                                                + state.best(),
                                        NamedTextColor.GOLD),
                                QualityStars.enabled(kitchen.api)));
            var name = text(page.key()).append(Component.text("  " + state.count() + "/2"));
            menu.button(
                    slot,
                    MenuIcons.of(
                            state.count() == 2 ? Material.ENCHANTED_BOOK : Material.BOOK,
                            name,
                            lore),
                    null);
            slot += 2;
        }
        menu.button(
                4,
                MenuIcons.of(Material.NAME_TAG, text("finished"), List.of(text("personal"))),
                null);
        menu.button(
                31,
                MenuIcons.of(Material.ARROW, Component.text("/요리"), List.of()),
                e -> menu.afterClick(player, back));
        menu.open(player);
    }
}
