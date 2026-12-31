package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * Market board (/시세, proposed). Lays out every species as an icon and shows its current factor.
 * Opens from economy line "Market Info" rank 1; at rank 2 adds ▲▼ trends versus 24 hours ago and
 * highlights sharply moving species; with "Market Forecast" adds the next-hour forecast (same basis
 * as /시세 &lt;species&gt;). Sort: by number · biggest rise · biggest drop. Main thread only.
 *
 * <p>Layout: the top row holds the note about the basic board (below rank 2); the middle 4 rows
 * hold 16 species in 4 columns with a margin on both sides; the bottom row has previous · sort
 * (rank 2) · next. The page is in the title.
 */
final class MarketBoard {

    /** Sort order. */
    enum Order {
        NUMBER,
        RISING,
        FALLING;

        Order next() {
            return switch (this) {
                case NUMBER -> RISING;
                case RISING -> FALLING;
                case FALLING -> NUMBER;
            };
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static final StatKey MARKET_INFO = StatKey.of("market_info");
    static final StatKey FORECAST = StatKey.of("feature_market_forecast");
    private static final int COLUMNS = 9;
    private static final int PER_PAGE = 4 * COLUMNS;

    private final HarborApi api;
    private final MarketEngine market;
    private final StationManager stations;

    MarketBoard(HarborApi api, MarketEngine market, StationManager stations) {
        this.api = api;
        this.market = market;
        this.stations = stations;
    }

    /** "Prices are on the fish market board" (names the market_board station if there is one). */
    void sendLocked(org.bukkit.command.CommandSender sender) {
        Component board =
                stations.boardName()
                        .map(Component::text)
                        .map(Component.class::cast)
                        .orElseGet(() -> api.messages().get("economy.market.board.default_name"));
        api.messages().send(sender, "economy.market.locked", Placeholder.component("board", board));
    }

    void open(Player player) {
        double info = api.modifiers().value(player.getUniqueId(), MARKET_INFO);
        if (info < 1) {
            sendLocked(player);
            return;
        }
        if (info < 2) {
            show(player, false, Order.NUMBER, 0);
            return;
        }
        openTrend(player);
    }

    /**
     * Clicked at a fish market price board (station market_board): everyone sees the current
     * prices; economy 'Market Info' rank 2 adds the 24-hour trend as with /시세.
     */
    void openAtBoard(Player player) {
        if (api.modifiers().value(player.getUniqueId(), MARKET_INFO) >= 2) {
            openTrend(player);
        } else {
            show(player, false, Order.NUMBER, 0);
        }
    }

    private void openTrend(Player player) {
        show(player, true, Order.NUMBER, 0);
    }

    private void show(Player player, boolean trend, Order order, int page) {
        Balance balance = api.content().snapshot().single(Balance.TYPE);
        double flat = balance.number("economy.market.board.flat", 0.01);
        int movers = balance.integer("economy.market.board.top_movers", 5);
        boolean forecast = api.modifiers().value(player.getUniqueId(), FORECAST) >= 1;
        List<FishDef> fish = new ArrayList<>(api.content().snapshot().all(FishDef.TYPE).values());
        Map<String, Double> changes = new HashMap<>();
        if (trend) {
            for (FishDef f : fish) {
                String id = f.id().toString();
                changes.put(
                        id,
                        MarketTrend.change(
                                market.coefficient(f.id()),
                                market.previousCoefficient(f.id()).orElse(Double.NaN)));
            }
        }
        Set<String> top = trend ? MarketTrend.topMovers(changes, movers, flat) : Set.of();
        Comparator<FishDef> byNumber = Comparator.comparingInt(FishDef::no);
        fish.sort(
                switch (order) {
                    case NUMBER -> byNumber;
                    case RISING ->
                            Comparator.comparingDouble(
                                            (FishDef f) ->
                                                    -changes.getOrDefault(f.id().toString(), 0.0))
                                    .thenComparing(byNumber);
                    case FALLING ->
                            Comparator.comparingDouble(
                                            (FishDef f) ->
                                                    changes.getOrDefault(f.id().toString(), 0.0))
                                    .thenComparing(byNumber);
                });
        int pages = Math.max(1, (fish.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        api.messages()
                                .get(
                                        "economy.market.board.title",
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(5);
        String baseItem = balance.string("items.fish_base_item").orElse("minecraft:cod");
        Material base = Optional.ofNullable(Material.matchMaterial(baseItem)).orElse(Material.COD);
        double multiplier = market.sellMultiplier(player.getUniqueId());
        int start = shown * PER_PAGE;
        menu.caption(0, (shown + 1) + " / " + pages);
        for (int i = 0; i < PER_PAGE && start + i < fish.size(); i++) {
            FishDef f = fish.get(start + i);
            menu.button(
                    9 + i, icon(base, f, changes, top, trend, forecast, flat, multiplier), null);
        }
        if (shown > 0) {
            menu.button(
                    45,
                    named(
                            Material.ARROW,
                            api.messages().get("economy.market.board.previous"),
                            List.of()),
                    e -> show(player, trend, order, shown - 1));
        }
        if (trend) {
            menu.button(
                    49,
                    named(
                            Material.HOPPER,
                            api.messages()
                                    .get(
                                            "economy.market.board.order",
                                            Placeholder.component(
                                                    "order",
                                                    api.messages()
                                                            .get(
                                                                    "economy.market.board.order_name."
                                                                            + order.key()))),
                            List.of(api.messages().get("economy.market.board.order_hint"))),
                    e -> show(player, trend, order.next(), 0));
        } else {
            menu.band(0);
            menu.button(
                    4,
                    named(
                            Material.BOOK,
                            api.messages().get("economy.market.board.basic"),
                            List.of(api.messages().get("economy.market.board.basic_hint"))),
                    null);
        }
        if (shown < pages - 1) {
            menu.button(
                    53,
                    named(
                            Material.ARROW,
                            api.messages().get("economy.market.board.next"),
                            List.of()),
                    e -> show(player, trend, order, shown + 1));
        }
        menu.open(player);
        if (menu.equals(player.getOpenInventory().getTopInventory().getHolder())) {
            if (!api.flags().hasPlayer(player.getUniqueId(), "journey/prices")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        player.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/prices");
            }
        }
    }

    private ItemStack icon(
            Material base,
            FishDef f,
            Map<String, Double> changes,
            Set<String> top,
            boolean trend,
            boolean forecast,
            double flat,
            double multiplier) {
        String id = f.id().toString();
        List<Component> lore = priceLines(f, multiplier);
        if (trend && market.previousCoefficient(f.id()).isPresent()) {
            double change = changes.getOrDefault(id, 0.0);
            MarketTrend.Direction dir = MarketTrend.direction(change, flat);
            lore.add(
                    api.messages()
                            .get(
                                    "economy.market.board.trend_"
                                            + dir.name().toLowerCase(Locale.ROOT),
                                    Placeholder.unparsed("change", percent(Math.abs(change)))));
            if (top.contains(id)) {
                lore.add(api.messages().get("economy.market.board.mover"));
            }
        }
        if (forecast) {
            OptionalDouble next = market.nextCoefficient(f.id());
            if (next.isPresent()) {
                lore.add(
                        api.messages()
                                .get(
                                        "economy.market.board.forecast",
                                        Placeholder.unparsed("coef", percent(next.getAsDouble()))));
            }
        }
        ItemStack stack =
                named(
                        base,
                        api.messages()
                                .get(
                                        "economy.market.board.fish",
                                        Placeholder.unparsed("no", String.valueOf(f.no())),
                                        Placeholder.component(
                                                "name", MarketBoardText.species(api, f))),
                        lore);
        ItemModels.apply(stack, f.model());
        if (top.contains(id)) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    List<Component> priceLines(FishDef f, double multiplier) {
        List<Component> lines = new ArrayList<>();
        List<Long> prices = market.prices(f, multiplier);
        if (prices.isEmpty()) {
            lines.add(api.messages().get("economy.market.board.unsellable"));
            return lines;
        }
        double coef = market.coefficient(f.id());
        lines.add(
                api.messages()
                        .get(
                                "economy.market.board.base",
                                Placeholder.unparsed("price", Integer.toString(f.basePrice()))));
        lines.add(
                api.messages()
                        .get(
                                "economy.market.board.coef",
                                Placeholder.unparsed(
                                        "coef",
                                        (coef > 1 ? "▲ " : coef < 1 ? "▼ " : "") + percent(coef))));
        lines.add(api.messages().get("economy.market.board.unit"));
        for (int i = 0; i < prices.size(); i++) {
            lines.add(
                    api.messages()
                            .get(
                                    "economy.market.board.quality",
                                    QualityStars.placeholder(
                                            api, "stars", Quality.of(i + 1).display()),
                                    Placeholder.unparsed(
                                            "price",
                                            wiki.creeper.harbor.common.ledger.Gold.price(
                                                    MarketMath.unitCents(
                                                                    f,
                                                                    Quality.of(i + 1),
                                                                    (f.sizeMin() + f.sizeMax()) / 2,
                                                                    coef,
                                                                    multiplier,
                                                                    market.balance())
                                                            .orElseThrow()))));
        }
        return lines;
    }

    static String percent(double v) {
        return String.format(Locale.ROOT, "%.1f", v * 100);
    }

    private static ItemStack named(Material material, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        if (!lore.isEmpty()) {
            stack.setData(
                    DataComponentTypes.LORE,
                    ItemLore.lore(
                            lore.stream()
                                    .map(
                                            c ->
                                                    c.decorationIfAbsent(
                                                            TextDecoration.ITALIC,
                                                            TextDecoration.State.FALSE))
                                    .toList()));
        }
        return stack;
    }
}
