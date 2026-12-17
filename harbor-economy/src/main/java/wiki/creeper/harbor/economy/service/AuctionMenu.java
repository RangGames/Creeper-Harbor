package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;

/**
 * Auction house screen (/경매 [category] · /경매 검색 · /경매 내목록). Clicking a slot opens a buy or cancel
 * confirmation screen. Main thread only.
 *
 * <p>Layout (proposed): the top row has the tabs (6 categories and my auctions; the selected one
 * glints and is marked "▶"); the middle 4 rows hold 16 listings in 4 columns with a margin on both
 * sides; the bottom row has the controls between the paging arrows: sort · search (and, while a
 * search is on, clear search) · trade history. The page is in the title. Trade history has tabs for
 * what I sold / bought and the way back in the bottom row.
 */
final class AuctionMenu {

    /** List state. */
    record View(
            String category, @Nullable String search, boolean mine, int page, AuctionSort sort) {

        View with(int nextPage) {
            return new View(category, search, mine, nextPage, sort);
        }
    }

    private static final int COLUMNS = 4;

    /** Listings per page (also the size of one database page). */
    static final int PAGE = 4 * COLUMNS;

    /** Trade history lines read at once; shown {@link #PAGE} per page. */
    private static final int HISTORY_LIMIT = 36;

    private static final int EMPTY = 22;
    private static final int NAV = 45;
    private static final int SORT = NAV + 2;
    private static final int SEARCH = NAV + 4;
    private static final int CLEAR_SEARCH = 8;
    private static final int HISTORY = NAV + 6;

    /** First category tab; my auctions follows the categories. */
    private static final int TABS = 1;

    private static final int MAX_CATEGORY_TABS = 6;

    private final HarborApi api;
    private final Logger log;
    private final AuctionListings listings;
    private final AuctionSettlement settlement;
    private final AuctionReturns returns;
    private final WantedBoard wanted;
    private final java.util.function.BooleanSupplier viewOnly;

    AuctionMenu(
            HarborApi api,
            Logger log,
            AuctionListings listings,
            AuctionSettlement settlement,
            AuctionReturns returns,
            WantedBoard wanted,
            java.util.function.BooleanSupplier viewOnly) {
        this.api = api;
        this.log = log;
        this.listings = listings;
        this.settlement = settlement;
        this.returns = returns;
        this.wanted = wanted;
        this.viewOnly = viewOnly;
    }

    /** /경매 [category] · /경매 검색 · /경매 내목록. Main thread. */
    void open(Player player, String category, @Nullable String search, boolean mine, int page) {
        open(player, new View(category, search, mine, page, AuctionSort.LATEST));
    }

    void open(Player player, View view) {
        var _ =
                listings.page(
                                view.category(),
                                view.search(),
                                view.mine() ? player.getUniqueId() : null,
                                view.page(),
                                view.sort(),
                                PAGE)
                        .thenAccept(rows -> show(player, view, rows))
                        .exceptionally(
                                e -> {
                                    log.warn("경매 목록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
                                    return null;
                                });
    }

    private void show(Player player, View view, List<Row> rows) {
        if (!player.isOnline()) {
            return;
        }
        Component title =
                api.messages()
                        .get(
                                view.mine()
                                        ? "economy.auction.title_mine"
                                        : "economy.auction.title",
                                Placeholder.component(
                                        "category",
                                        api.messages()
                                                .get(
                                                        "economy.auction.category."
                                                                + view.category())),
                                Placeholder.unparsed("page", String.valueOf(view.page() + 1)));
        Menu menu = new Menu(title, 6);
        menu.band(0).band(5);
        // Top row: category tabs · my auctions
        int categories = Math.min(AuctionHouse.CATEGORIES.size(), MAX_CATEGORY_TABS);
        for (int i = 0; i < categories; i++) {
            String cat = AuctionHouse.CATEGORIES.get(i);
            boolean selected = cat.equals(view.category()) && !view.mine();
            menu.button(
                    TABS + i,
                    tab(
                            categoryIcon(cat),
                            api.messages().get("economy.auction.category." + cat),
                            selected),
                    e -> open(player, new View(cat, view.search(), false, 0, view.sort())));
        }
        menu.button(
                TABS + categories,
                tab(Material.CHEST, api.messages().get("economy.auction.my_listings"), view.mine()),
                e -> open(player, new View("all", null, true, 0, AuctionSort.LATEST)));
        menu.button(
                46,
                named(
                        Material.WRITABLE_BOOK,
                        api.messages().get("harbor_trade.wanted"),
                        List.of(api.messages().get("harbor_trade.wanted_hint"))),
                e -> wanted.open(player, viewOnly.getAsBoolean(), 0));
        // Middle: listings
        for (int i = 0; i < rows.size() && i < PAGE; i++) {
            Row row = rows.get(i);
            menu.button(
                    MenuGrid.showcase(i),
                    icon(row, view.mine()),
                    viewOnly.getAsBoolean() ? null : e -> clicked(player, row, view.mine()));
        }
        if (rows.isEmpty()) {
            menu.button(
                    EMPTY,
                    named(Material.PAPER, api.messages().get("economy.auction.empty"), List.of()),
                    null);
        }
        // Bottom row: previous · sort · search (· clear search) · trade history · next
        if (view.page() > 0) {
            menu.button(
                    NAV,
                    named(
                            Material.ARROW,
                            api.messages().get("economy.auction.previous"),
                            List.of()),
                    e -> open(player, view.with(view.page() - 1)));
        }
        menu.button(
                SORT,
                named(
                        Material.HOPPER,
                        api.messages()
                                .get(
                                        "economy.auction.sort",
                                        Placeholder.component(
                                                "sort",
                                                api.messages()
                                                        .get(
                                                                "economy.auction.sort_name."
                                                                        + view.sort().key()))),
                        List.of(api.messages().get("economy.auction.sort_hint"))),
                e ->
                        open(
                                player,
                                new View(
                                        view.category(),
                                        view.search(),
                                        view.mine(),
                                        0,
                                        view.sort().next())));
        String search = view.search();
        menu.button(
                SEARCH,
                named(
                        Material.NAME_TAG,
                        api.messages().get("economy.auction.search"),
                        search == null
                                ? List.of(api.messages().get("economy.auction.search_hint"))
                                : List.of(
                                        api.messages()
                                                .get(
                                                        "economy.auction.search_current",
                                                        Placeholder.unparsed("search", search)),
                                        Component.empty(),
                                        api.messages().get("economy.auction.search_hint"))),
                e -> askSearch(player, view));
        if (search != null) {
            menu.button(
                    CLEAR_SEARCH,
                    named(
                            Material.BARRIER,
                            api.messages().get("economy.auction.clear_search_name"),
                            List.of(api.messages().get("economy.auction.clear_search"))),
                    e ->
                            open(
                                    player,
                                    new View(view.category(), null, view.mine(), 0, view.sort())));
        }
        menu.button(
                HISTORY,
                named(
                        Material.WRITABLE_BOOK,
                        api.messages().get("economy.auction.history"),
                        List.of(api.messages().get("economy.auction.history_hint"))),
                e -> history(player, true, view));
        if (rows.size() >= PAGE) {
            menu.button(
                    NAV + 8,
                    named(Material.ARROW, api.messages().get("economy.auction.next"), List.of()),
                    e -> open(player, view.with(view.page() + 1)));
        }
        menu.open(player);
    }

    private void askSearch(Player player, View view) {
        player.closeInventory();
        api.dialogs()
                .input(
                        player,
                        api.messages().get("economy.auction.search"),
                        List.of(api.messages().get("economy.auction.search_body")),
                        api.messages().get("economy.auction.search_label"),
                        view.search() == null ? "" : view.search(),
                        32,
                        false,
                        api.messages().get("economy.auction.yes"),
                        api.messages().get("economy.auction.no"),
                        text ->
                                open(
                                        player,
                                        new View(
                                                view.category(),
                                                text.isBlank() ? null : text,
                                                view.mine(),
                                                0,
                                                view.sort())));
    }

    // ------------------------------------------------------------------ Trade history

    void history(Player player) {
        history(player, true, new View("all", null, false, 0, AuctionSort.LATEST));
    }

    private void history(Player player, boolean sold, View back) {
        var _ =
                listings.history(player.getUniqueId(), sold, HISTORY_LIMIT)
                        .thenAccept(rows -> showHistory(player, sold, back, rows, 0))
                        .exceptionally(
                                e -> {
                                    log.warn("경매 기록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
                                    return null;
                                });
    }

    private void showHistory(
            Player player,
            boolean sold,
            View back,
            List<AuctionListings.HistoryRow> rows,
            int page) {
        if (!player.isOnline()) {
            return;
        }
        int pages = Math.max(1, (rows.size() + PAGE - 1) / PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        api.messages()
                                .get(
                                        sold
                                                ? "economy.auction.history_sold"
                                                : "economy.auction.history_bought",
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.button(
                3,
                tab(
                        Material.GOLD_INGOT,
                        api.messages().get("economy.auction.history_tab_sold"),
                        sold),
                sold ? null : e -> history(player, true, back));
        menu.button(
                5,
                tab(
                        Material.CHEST,
                        api.messages().get("economy.auction.history_tab_bought"),
                        !sold),
                sold ? e -> history(player, false, back) : null);
        if (shown > 0) {
            menu.button(
                    NAV,
                    named(
                            Material.ARROW,
                            api.messages().get("economy.auction.previous"),
                            List.of()),
                    e -> showHistory(player, sold, back, rows, shown - 1));
        }
        menu.button(
                NAV + 4,
                named(Material.ARROW, api.messages().get("economy.auction.back"), List.of()),
                e -> open(player, back));
        if (shown < pages - 1) {
            menu.button(
                    NAV + 8,
                    named(Material.ARROW, api.messages().get("economy.auction.next"), List.of()),
                    e -> showHistory(player, sold, back, rows, shown + 1));
        }
        int start = shown * PAGE;
        for (int i = 0; i < PAGE && start + i < rows.size(); i++) {
            AuctionListings.HistoryRow row = rows.get(start + i);
            TagResolver[] tags = {
                Placeholder.unparsed("name", row.itemName()),
                Placeholder.unparsed("amount", String.valueOf(row.amount())),
                Placeholder.unparsed("price", String.valueOf(row.price())),
                Placeholder.unparsed("fee", String.valueOf(row.fee())),
                Placeholder.unparsed("net", String.valueOf(row.price() - row.fee())),
                Placeholder.unparsed("time", AuctionHouse.formatTime(api, row.soldAt()))
            };
            List<Component> lore = new ArrayList<>();
            lore.add(api.messages().get("economy.auction.history_price", tags));
            if (row.sold()) {
                lore.add(api.messages().get("economy.auction.history_net", tags));
                if (row.held()) {
                    lore.add(api.messages().get("economy.auction.history_held", tags));
                }
            }
            lore.add(api.messages().get("economy.auction.history_time", tags));
            menu.button(
                    MenuGrid.showcase(i),
                    named(
                            row.sold() ? Material.GOLD_INGOT : Material.CHEST,
                            api.messages().get("economy.auction.history_name", tags),
                            lore),
                    null);
        }
        if (rows.isEmpty()) {
            menu.button(
                    EMPTY,
                    named(
                            Material.PAPER,
                            api.messages().get("economy.auction.history_empty"),
                            List.of()),
                    null);
        }
        menu.open(player);
    }

    // ------------------------------------------------------------------ Icons

    private ItemStack icon(Row row, boolean mine) {
        ItemStack icon = row.item();
        List<Component> lore =
                new ArrayList<>(
                        Optional.ofNullable(icon.getData(DataComponentTypes.LORE))
                                .map(ItemLore::lines)
                                .orElse(List.of()));
        Duration left = Duration.between(Instant.now(), row.expiresAt());
        TagResolver[] tags = {
            Placeholder.unparsed("price", String.valueOf(row.price())),
            Placeholder.unparsed("unit", String.valueOf(row.price() / Math.max(1, row.amount()))),
            Placeholder.unparsed("seller", row.sellerName()),
            Placeholder.unparsed("hours", String.valueOf(Math.max(0, left.toHours()))),
            Placeholder.unparsed("minutes", String.valueOf(Math.max(0, left.toMinutesPart()))),
            Placeholder.unparsed("ref", String.valueOf(row.refPrice()))
        };
        if (!lore.isEmpty()) {
            lore.add(Component.empty());
        }
        lore.add(api.messages().get("economy.auction.lore.price", tags));
        if (row.amount() > 1) {
            lore.add(api.messages().get("economy.auction.lore.unit", tags));
        }
        lore.add(api.messages().get("economy.auction.lore.seller", tags));
        lore.add(
                api.messages()
                        .get(
                                left.isNegative()
                                        ? "economy.auction.lore.expired"
                                        : "economy.auction.lore.left",
                                tags));
        lore.add(Component.empty());
        lore.add(
                api.messages()
                        .get(
                                viewOnly.getAsBoolean()
                                        ? "economy.auction.browse_hint"
                                        : mine
                                                ? "economy.auction.lore.cancel"
                                                : "economy.auction.lore.buy",
                                tags));
        icon.setData(DataComponentTypes.LORE, ItemLore.lore(plain(lore)));
        return icon;
    }

    private static List<Component> plain(List<Component> lines) {
        return lines.stream()
                .map(c -> c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
                .toList();
    }

    private static ItemStack named(Material material, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        if (!lore.isEmpty()) {
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(plain(lore)));
        }
        return stack;
    }

    /** A top-row tab: the selected one glints and is marked "▶"; the others carry the hint. */
    private ItemStack tab(Material material, Component name, boolean selected) {
        ItemStack stack =
                named(
                        material,
                        api.messages()
                                .get(
                                        selected
                                                ? "economy.auction.tab_selected"
                                                : "economy.auction.tab",
                                        Placeholder.component("name", name)),
                        selected
                                ? List.of()
                                : List.of(api.messages().get("economy.auction.tab_hint")));
        if (selected) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    /** Tab icon of a category (paper for one this screen does not know). */
    private static Material categoryIcon(String category) {
        return switch (category) {
            case "all" -> Material.COMPASS;
            case "fish" -> Material.COD;
            case "gear" -> Material.FISHING_ROD;
            case "bait" -> Material.WHEAT_SEEDS;
            case "material" -> Material.IRON_INGOT;
            case "food" -> Material.COOKED_COD;
            default -> Material.PAPER;
        };
    }

    private void clicked(Player player, Row row, boolean mine) {
        if (viewOnly.getAsBoolean()) {
            // Lobby: listings are only shown; trades are made on the main server

            return;
        }
        player.closeInventory();
        TagResolver[] tags = {
            Placeholder.unparsed("name", row.itemName()),
            Placeholder.unparsed("amount", String.valueOf(row.amount())),
            Placeholder.unparsed("price", String.valueOf(row.price())),
            Placeholder.unparsed("seller", row.sellerName())
        };
        if (mine || row.seller().equals(player.getUniqueId())) {
            api.dialogs()
                    .confirm(
                            player,
                            api.messages().get("economy.auction.cancel_title"),
                            List.of(api.messages().get("economy.auction.cancel_body", tags)),
                            api.messages().get("economy.auction.yes"),
                            api.messages().get("economy.auction.no"),
                            ok -> {
                                if (ok) {
                                    returns.cancel(player, row.id());
                                }
                            });
            return;
        }
        api.dialogs()
                .confirm(
                        player,
                        api.messages().get("economy.auction.buy_title"),
                        List.of(api.messages().get("economy.auction.buy_body", tags)),
                        api.messages().get("economy.auction.yes"),
                        api.messages().get("economy.auction.no"),
                        ok -> {
                            if (ok) {
                                var _ = settlement.buy(player, row);
                            }
                        });
    }
}
