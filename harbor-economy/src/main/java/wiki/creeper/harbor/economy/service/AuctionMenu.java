package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;

/**
 * Auction house screen (/경매 [category] · /경매 검색 · /경매 내목록). Clicking a slot opens a buy or cancel
 * confirmation screen. Main thread only.
 *
 * <p>The market has seven tabs, four full listing rows and a control bar. The separate history
 * screen keeps its four-column showcase.
 */
final class AuctionMenu {

    /** List state. */
    record View(
            String category, @Nullable String search, boolean mine, int page, AuctionSort sort) {

        View with(int nextPage) {
            return new View(category, search, mine, nextPage, sort);
        }
    }

    static final View ALL = new View("all", null, false, 0, AuctionSort.LATEST);
    private static final int HISTORY_PAGE = 4;

    /** Listings per page (also the size of one database page). */
    static final int PAGE = 36;

    /** Trade history lines read at once; shown {@link #HISTORY_PAGE} per page. */
    private static final int HISTORY_LIMIT = 36;

    private static final int EMPTY = 22;
    private static final int NAV = 45;
    private static final int SORT = NAV;
    private static final int SEARCH = NAV + 8;
    private static final int LIST_HELD = 7;
    private static final int CLEAR_SEARCH = 8;
    private static final int HISTORY = NAV + 2;

    /** First category tab; my auctions follows the categories. */
    private static final int TABS = 0;

    private static final int MAX_CATEGORY_TABS = 6;

    private final HarborApi api;
    private final Logger log;
    private final AuctionListings listings;
    private final AuctionSettlement settlement;
    private final AuctionReturns returns;
    private final WantedBoard wanted;
    private final AuctionLister lister;
    private final java.util.function.BooleanSupplier viewOnly;

    AuctionMenu(
            HarborApi api,
            Logger log,
            AuctionListings listings,
            AuctionSettlement settlement,
            AuctionReturns returns,
            WantedBoard wanted,
            AuctionLister lister,
            java.util.function.BooleanSupplier viewOnly) {
        this.api = api;
        this.log = log;
        this.listings = listings;
        this.settlement = settlement;
        this.returns = returns;
        this.wanted = wanted;
        this.lister = lister;
        this.viewOnly = viewOnly;
    }

    /** /경매 [category] · /경매 검색 · /경매 내목록. Main thread. */
    void open(Player player, String category, @Nullable String search, boolean mine, int page) {
        open(player, new View(category, search, mine, page, AuctionSort.LATEST));
    }

    void open(Player player, View view) {
        if (!AuctionDialogs.available(api, player)) return;
        var current = AuctionDialogs.reserve(api, player);
        var _ =
                listings.page(
                                view.category(),
                                view.search(),
                                view.mine() ? player.getUniqueId() : null,
                                view.page(),
                                view.sort(),
                                PAGE)
                        .thenAccept(
                                result -> {
                                    if (current.getAsBoolean())
                                        show(
                                                player,
                                                view.with(result.page()),
                                                result.rows(),
                                                result.pages(),
                                                result.picks());
                                })
                        .exceptionally(
                                e -> {
                                    log.warn("경매 목록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
                                    return null;
                                });
    }

    private static final class AuctionPanel extends Menu
            implements wiki.creeper.harbor.core.api.BareScreen {
        AuctionPanel(int tab, int page, int pages, Component borders) {
            super(AuctionMenu.panel(tab, page, pages).append(borders), 6);
        }

        @Override
        public Menu button(int slot, ItemStack item, @Nullable ClickHandler handler) {
            // The final texture owns the toolbar art. Keep the item only for hover text and clicks.
            if (slot >= NAV)
                item.setData(
                        DataComponentTypes.ITEM_MODEL,
                        net.kyori.adventure.key.Key.key("harbor:ui/blank"));
            if (slot < 7) item.unsetData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE);
            return super.button(slot, item, handler);
        }
    }

    static Component panel(int tab, int page, int pages) {
        String label = (page + 1) + "/" + pages;
        if (GlyphText.width(Component.text(label)) > 32) label = Integer.toString(page + 1);
        String frame =
                "\ue000\ue100\ue001"
                        + (char) (0xe010 + tab)
                        + "\ue101\ue002"
                        + (char) (0xe020 + tab);
        return Component.text(frame, net.kyori.adventure.text.format.NamedTextColor.WHITE)
                .font(Key.key("harbor:auction"))
                .shadowColor(net.kyori.adventure.text.format.ShadowColor.none())
                .append(centered("경매장", 80, 0x542811))
                .append(centered(label, 107, 0xffedc3));
    }

    // Center relative to the inventory title's pen. The text shader handles vertical placement.
    private static Component centered(String text, int center, int color) {
        Component label =
                Component.text(text, TextColor.color(color)).font(Key.key("minecraft:default"));
        float width = GlyphText.width(label);
        float left = Math.round(2 * center - width) / 2f;
        return Component.text(GlyphText.space(left))
                .font(GlyphText.SPACE_FONT)
                .append(label)
                .append(Component.text(GlyphText.space(-left - width)).font(GlyphText.SPACE_FONT));
    }

    static Component borders(List<Row> rows, java.util.Map<Long, Integer> picks) {
        var layer =
                Component.text()
                        .font(Key.key("harbor:story_panels"))
                        .color(net.kyori.adventure.text.format.NamedTextColor.WHITE)
                        .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
        for (int i = 0; i < Math.min(6, rows.size()); i++) {
            int tier = picks.getOrDefault(rows.get(i).id(), 0);
            if (tier == 0) continue;
            // Each 18px socket uses the pack's paired column advances to return the pen to zero.
            layer.append(
                    Component.text(
                            ""
                                    + (char) (0xe010 + i)
                                    + (char) (tier == 2 ? 0xe204 : 0xe203)
                                    + (char) (0xe020 + i)));
        }
        return layer.build();
    }

    private void show(
            Player player,
            View view,
            List<Row> rows,
            int pages,
            java.util.Map<Long, Integer> picks) {
        if (!player.isOnline()) {
            return;
        }
        int selectedTab =
                view.mine()
                        ? MAX_CATEGORY_TABS
                        : Math.max(0, AuctionHouse.CATEGORIES.indexOf(view.category()));
        Menu menu = new AuctionPanel(selectedTab, view.page(), pages, borders(rows, picks));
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
        if (!viewOnly.getAsBoolean()) {
            menu.button(
                    LIST_HELD,
                    named(
                            Material.GOLD_INGOT,
                            api.messages().get("auction_ui.list"),
                            List.of(api.messages().get("auction_ui.list_tip"))),
                    e ->
                            menu.afterClick(
                                    player,
                                    () -> {
                                        player.closeInventory();
                                        lister.askPrice(player, () -> open(player, view));
                                    }));
        }
        menu.button(
                46,
                named(
                        Material.WRITABLE_BOOK,
                        api.messages().get("harbor_trade.wanted"),
                        List.of(api.messages().get("harbor_trade.wanted_hint"))),
                e -> wanted.open(player, new WantedBoard.View(viewOnly.getAsBoolean(), 0, view)));
        // Middle: listings
        for (int i = 0; i < rows.size() && i < PAGE; i++) {
            Row row = rows.get(i);
            menu.button(
                    9 + i,
                    icon(
                            row,
                            view.mine() || row.seller().equals(player.getUniqueId()),
                            picks.getOrDefault(row.id(), 0)),
                    viewOnly.getAsBoolean()
                            ? null
                            : e -> menu.afterClick(player, () -> clicked(player, row, view)));
        }
        if (rows.isEmpty()) {
            menu.button(
                    EMPTY,
                    named(Material.PAPER, api.messages().get("economy.auction.empty"), List.of()),
                    null);
        }
        // Bottom row: sort · wanted · history · previous · page · next · search
        if (view.page() > 0) {
            menu.button(
                    NAV + 4,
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
                e -> menu.afterClick(player, () -> askSearch(player, view)));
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
        if (view.page() + 1 < pages) {
            menu.button(
                    NAV + 7,
                    named(Material.ARROW, api.messages().get("economy.auction.next"), List.of()),
                    e -> open(player, view.with(view.page() + 1)));
        }
        menu.guide(GuideTopic.AUCTION).open(player);
        if (menu.equals(player.getOpenInventory().getTopInventory().getHolder())) {
            if (!api.flags().hasPlayer(player.getUniqueId(), "journey/auction")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        player.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/auction");
            }
        }
    }

    void askSearch(Player player, View view) {
        if (!AuctionDialogs.available(api, player)) return;
        player.closeInventory();
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        api.messages().get("economy.auction.search"),
                        List.of(api.messages().get("economy.auction.search_body")),
                        api.messages().get("economy.auction.search_label"),
                        view.search() == null || view.search().length() > 32 ? "" : view.search(),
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
                                                view.sort())),
                        () -> open(player, view));
    }

    // ------------------------------------------------------------------ Trade history

    void history(Player player) {
        history(player, true, ALL);
    }

    private void history(Player player, boolean sold, View back) {
        if (!AuctionDialogs.available(api, player)) return;
        var current = AuctionDialogs.reserve(api, player);
        var _ =
                listings.history(player.getUniqueId(), sold, HISTORY_LIMIT)
                        .thenAccept(
                                rows -> {
                                    if (current.getAsBoolean())
                                        showHistory(player, sold, back, rows, 0);
                                })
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
        int pages = Math.max(1, (rows.size() + HISTORY_PAGE - 1) / HISTORY_PAGE);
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
        menu.selected(sold ? 3 : 5, true);
        int start = shown * HISTORY_PAGE;
        for (int i = 0; i < HISTORY_PAGE && start + i < rows.size(); i++) {
            AuctionListings.HistoryRow row = rows.get(start + i);
            TagResolver[] tags = {
                Placeholder.unparsed("name", row.itemName()),
                Placeholder.unparsed("amount", String.valueOf(row.amount())),
                Placeholder.unparsed("price", AuctionDialogs.gold(row.price())),
                Placeholder.unparsed("fee", AuctionDialogs.gold(row.fee())),
                Placeholder.unparsed("net", AuctionDialogs.gold(row.price() - row.fee())),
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
                    9 + 9 * i,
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
        menu.guide(GuideTopic.AUCTION).open(player);
    }

    // ------------------------------------------------------------------ Icons

    private ItemStack icon(Row row, boolean mine, int tier) {
        ItemStack icon = row.item();
        List<Component> lore =
                new ArrayList<>(
                        Optional.ofNullable(icon.getData(DataComponentTypes.LORE))
                                .map(ItemLore::lines)
                                .orElse(List.of()));
        if (!lore.isEmpty()) lore.add(Component.empty());
        if (tier > 0)
            lore.add(
                    api.messages()
                            .get(
                                    tier == 2
                                            ? "economy.auction.featured_plus"
                                            : "economy.auction.featured_premium"));
        lore.addAll(listingLore(api.messages(), row, mine, viewOnly.getAsBoolean(), Instant.now()));
        icon.setData(DataComponentTypes.LORE, ItemLore.lore(plain(lore)));
        return icon;
    }

    static List<Component> listingLore(
            wiki.creeper.harbor.core.api.MessageService messages,
            Row row,
            boolean mine,
            boolean browse,
            Instant now) {
        Duration left = Duration.between(now, row.expiresAt());
        TagResolver[] tags = {
            Placeholder.unparsed("price", AuctionDialogs.gold(row.price())),
            Placeholder.unparsed("amount", Integer.toString(row.amount())),
            Placeholder.unparsed(
                    "unit", AuctionDialogs.gold(row.price() / Math.max(1, row.amount()))),
            Placeholder.unparsed("seller", row.sellerName()),
            Placeholder.unparsed("hours", Long.toString(left.toHours())),
            Placeholder.unparsed("minutes", Integer.toString(left.toMinutesPart()))
        };
        List<Component> lines = new ArrayList<>();
        lines.add(messages.get("economy.auction.lore.price", tags));
        if (row.amount() > 1) lines.add(messages.get("economy.auction.lore.unit", tags));
        lines.add(messages.get("economy.auction.lore.seller", tags));
        if (!left.isPositive()) {
            lines.add(messages.get("economy.auction.lore.expired", tags));
            return lines;
        }
        lines.add(
                messages.get(
                        left.toMinutes() == 0
                                ? "economy.auction.lore.soon"
                                : "economy.auction.lore.left",
                        tags));
        lines.add(Component.empty());
        lines.add(
                messages.get(
                        browse
                                ? "economy.auction.browse_hint"
                                : mine ? "economy.auction.lore.cancel" : "economy.auction.lore.buy",
                        tags));
        return lines;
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

    private void clicked(Player player, Row row, View view) {
        if (viewOnly.getAsBoolean() || !AuctionDialogs.available(api, player)) return;
        player.closeInventory();
        if (!row.expiresAt().isAfter(Instant.now())) {
            api.messages().send(player, "economy.auction.gone");
            return;
        }
        TagResolver[] tags = {
            Placeholder.unparsed("name", row.itemName()),
            Placeholder.unparsed("amount", String.valueOf(row.amount())),
            Placeholder.unparsed("price", AuctionDialogs.gold(row.price())),
            Placeholder.unparsed("seller", row.sellerName())
        };
        boolean mine = view.mine() || row.seller().equals(player.getUniqueId());
        String key = mine ? "economy.auction.cancel" : "economy.auction.buy";
        api.dialogs()
                .afterRegistration()
                .confirm(
                        player,
                        api.messages().get(key + "_title"),
                        List.of(api.messages().get(key + "_body", tags)),
                        api.messages().get("economy.auction.yes"),
                        api.messages().get("economy.auction.no"),
                        ok -> {
                            if (viewOnly.getAsBoolean() || !AuctionDialogs.available(api, player))
                                return;
                            if (!ok) open(player, view);
                            else if (mine) returns.cancel(player, row.id());
                            else {
                                var _ = settlement.buy(player, row);
                            }
                        });
    }
}
