package wiki.creeper.harbor.economy.service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.api.AuctionListingInfo;
import wiki.creeper.harbor.economy.api.AuctionPage;
import wiki.creeper.harbor.economy.api.AuctionService;
import wiki.creeper.harbor.economy.api.AuctionTrades;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.content.StationDef;

/**
 * Auction house (docs 20 7.4 auction rules, listing, buying, expiry). An item is in exactly one
 * place at any moment (inventory → auction row → mailbox).
 *
 * <ul>
 *   <li>Listing: checks (slots, tradable, listing price range, new account) → take the item from
 *       the hand and hold it → in one transaction, insert auction_listing + listing fee
 *       AUCTION_LIST_FEE + fish_ledger ACTIVE → IN_AUCTION. The active_uid unique key blocks a
 *       second listing of the same unique item. On failure the item is returned.
 *   <li>Buying: one CurrencyService.atomic transaction: buyer −price (AUCTION_BUY) + seller +price
 *       (AUCTION_SALE) −fee (AUCTION_FEE) + auction row FOR UPDATE check and SOLD + auction_sale +
 *       fish_ledger IN_AUCTION → ACTIVE + insert the won item into mail. If the suspicion score is
 *       high, the seller's share goes into HELD mail gold instead of the ledger. After commit, if
 *       the buyer is online and has space, it is claimed immediately.
 *   <li>Expiry and cancellation: auction row EXPIRED/CANCELLED + return to the seller's mail +
 *       ledger ACTIVE in one transaction. The listing fee is not refunded.
 * </ul>
 *
 * The sale fee rate is set at listing time from the seller's modifiers (economy line tier 2 4%,
 * tier 3 3%) and stored in the row (same rate even if the seller is offline).
 *
 * <p>Only the public entry points live here; listing is handled by {@link AuctionLister}, queries
 * and caching by {@link AuctionListings}, buying and settlement by {@link AuctionSettlement},
 * cancellation and expiry by {@link AuctionReturns}, and the list screen by {@link AuctionMenu}.
 */
public final class AuctionHouse implements AuctionService {

    /** Sale notice (harbor:auction, proposed). Shown by the server the seller is on. */
    public record SoldNotice(UUID seller, String itemName, long price, long net, boolean held) {}

    /** Auction row. itemData is the serialized bytes in Base64. */
    record Row(
            long id,
            UUID seller,
            String sellerName,
            @Nullable UUID itemUuid,
            String itemId,
            String itemName,
            String category,
            String grade,
            boolean trapSrc,
            String itemData,
            int amount,
            long price,
            long refPrice,
            double saleFeeRate,
            Instant expiresAt,
            Instant createdAt) {

        ItemStack item() {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(itemData));
        }

        AuctionListingInfo info() {
            return info(null);
        }

        AuctionListingInfo withIcon() {
            // Only these families have alternative inventory models. Inspect the escrow copy,
            // after the seller's personal cosmetic has been removed, never their live inventory.
            if (!(itemId.startsWith("harbor:fish/") && itemUuid != null)
                    && !itemId.startsWith("harbor:item/rod/")) return info();
            try {
                var model =
                        item().getData(
                                        io.papermc.paper.datacomponent.DataComponentTypes
                                                .ITEM_MODEL);
                return info(model == null ? null : variantKey(itemId, model.asString()));
            } catch (RuntimeException ignored) {
                // Unsupported legacy stacks must not hide the remaining page.
                return info();
            }
        }

        private AuctionListingInfo info(@Nullable String iconKey) {
            return new AuctionListingInfo(
                    id,
                    seller,
                    sellerName,
                    itemId,
                    itemName,
                    category,
                    amount,
                    price,
                    expiresAt,
                    createdAt,
                    iconKey);
        }
    }

    static @Nullable String variantKey(String itemId, String model) {
        if (model.length() > 160) return null;
        String prefix;
        if (itemId.startsWith("harbor:fish/")) prefix = "harbor:fish/yoonseul/";
        else if (itemId.startsWith("harbor:item/rod/")) prefix = "harbor:cosmetic/rod/";
        else return null;
        if (!model.startsWith(prefix)) return null;
        String suffix = model.substring(prefix.length());
        return suffix.matches("[a-z0-9_-]+([./][a-z0-9_-]+)*")
                        && !suffix.endsWith(".png")
                        && !suffix.endsWith(".webp")
                        && !suffix.endsWith(".json")
                ? model
                : null;
    }

    /** Category (button order on the bottom row of the menu). */
    static final List<String> CATEGORIES =
            List.of("all", "fish", "gear", "bait", "material", "food");

    static final Channel<SoldNotice> SOLD = new Channel<>("harbor:auction", SoldNotice.class);

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT);

    private final HarborApi api;
    private final Tasks tasks;
    private final MarketEngine market;
    private final StationManager stations;
    private final AuctionListings listings;
    private final AuctionLister lister;
    private final AuctionSettlement settlement;
    private final AuctionReturns returns;
    private final AuctionMenu menu;
    final WantedBoard wanted;

    public AuctionHouse(
            HarborApi api,
            Tasks tasks,
            Logger log,
            MarketEngine market,
            MailManager mail,
            TradeGuard guard,
            FraudMonitor fraud,
            StationManager stations) {
        this.api = api;
        this.tasks = tasks;
        this.market = market;
        this.stations = stations;
        this.listings = new AuctionListings(api, tasks, this);
        this.lister = new AuctionLister(api, tasks, log, market, mail, guard, this, listings);
        this.settlement =
                new AuctionSettlement(api, tasks, log, mail, guard, fraud, this, listings);
        this.returns = new AuctionReturns(api, tasks, log, mail, guard, this, listings);
        this.wanted = new WantedBoard(api, tasks, log, this);
        this.menu =
                new AuctionMenu(
                        api, log, listings, settlement, returns, wanted, lister, () -> viewOnly);
    }

    public void start() {
        api.bus()
                .subscribe(
                        SOLD,
                        envelope ->
                                tasks.main()
                                        .execute(
                                                () -> {
                                                    SoldNotice n = envelope.payload();
                                                    Player seller = Bukkit.getPlayer(n.seller());
                                                    if (seller != null) {
                                                        api.messages()
                                                                .send(
                                                                        seller,
                                                                        n.held()
                                                                                ? "economy.auction.sold_held"
                                                                                : "economy.auction.sold",
                                                                        Placeholder.unparsed(
                                                                                "name",
                                                                                n.itemName()),
                                                                        Placeholder.unparsed(
                                                                                "price",
                                                                                AuctionDialogs.gold(
                                                                                        n.price())),
                                                                        Placeholder.unparsed(
                                                                                "net",
                                                                                AuctionDialogs.gold(
                                                                                        n.net())));
                                                    }
                                                }));
        // Process expiry every minute (only the one server that acquires the lock)
        var _ =
                tasks.timer(
                        20 * 30,
                        20 * 60,
                        () -> {
                            if (viewOnly) {
                                return; // expiry is the main servers' job
                            }
                            var _ = tasks.async(this::expireDue);
                        });
    }

    EconomyBalance balance() {
        return market.balance();
    }

    static String formatTime(HarborApi api, Instant instant) {
        return TIME.format(instant.atZone(api.time().zone()));
    }

    /** Ledger and mail reference ID for an auction. */
    static String ref(long listingId) {
        return "auction:" + listingId;
    }

    // ------------------------------------------------------------------ Listing

    private static final HarborId MARKET = HarborId.parse("station/market_board");

    /** The harbor market stays usable without the removed auction interaction entity. */
    boolean nearBoard(Player player) {
        double radius = balance().auctionBoardRadius();
        var at = java.util.Objects.requireNonNull(player.getLocation());
        double marketDistanceSquared =
                stations.get(MARKET)
                        .filter(s -> s.kind() == StationDef.Kind.MARKET_BOARD)
                        .flatMap(stations::location)
                        .filter(loc -> player.getWorld().equals(loc.getWorld()))
                        .map(at::distanceSquared)
                        .orElse(Double.POSITIVE_INFINITY);
        boolean nearStaff =
                stations.nearbyStaff(player, radius, "npc/fish_market", "npc/auctioneer")
                        .isPresent();
        return tradingArea(api.infra().serverId(), radius, marketDistanceSquared, nearStaff);
    }

    static boolean tradingArea(
            String serverId, double radius, double marketDistanceSquared, boolean nearStaff) {
        return serverId.equals("play") && (nearStaff || marketDistanceSquared <= radius * radius);
    }

    private boolean viewOnly;

    /**
     * Lobby (proposed): listings can be browsed there, but listing, buying and cancelling are done
     * on the main server.
     */
    public void viewOnly() {
        viewOnly = true;
    }

    /**
     * Tells the player the action needs the main server. True if this server is view-only. Also
     * checked where the trade itself starts (settlement, returns, lister), since the menu calls
     * those directly.
     */
    boolean refuse(Player player) {
        if (viewOnly) {
            api.messages().send(player, "economy.main_only");
        }
        return viewOnly;
    }

    private static CompletableFuture<TradeResult> refused() {
        return CompletableFuture.completedFuture(
                new TradeResult(TradeResult.Status.LOCKED, 0, 0, 0));
    }

    /** /경매 등록 <price>: lists the held item as a whole stack (confirmation screen). */
    public void startListing(Player player, long price) {
        if (refuse(player)) {
            return;
        }
        lister.startListing(player, price);
    }

    // ------------------------------------------------------------------ Queries

    /**
     * One page of active listings (read on a virtual thread, completed on the main thread). The
     * first page per category is cached for 30 seconds.
     *
     * @param search name search term (null for none)
     * @param seller restrict to a seller (null for all)
     */
    CompletableFuture<List<Row>> page(
            String category, @Nullable String search, @Nullable UUID seller, int page) {
        return listings.page(category, search, seller, page);
    }

    @Override
    public CompletableFuture<List<AuctionListingInfo>> active(
            @Nullable String category, int limit) {
        return page(category == null ? "all" : category, null, null, 0)
                .thenApply(rows -> rows.stream().limit(limit).map(Row::info).toList());
    }

    @Override
    public CompletableFuture<AuctionPage> activePage(
            @Nullable String category, long cursor, int limit) {
        int size = Math.clamp(limit, 1, AuctionPage.MAX_LIMIT);
        return listings.after(category == null ? "all" : category, cursor, size + 1)
                .thenApplyAsync(
                        result -> {
                            var rows = result.rows();
                            // one extra row tells whether more follow
                            List<AuctionListingInfo> items =
                                    rows.stream().limit(size).map(Row::withIcon).toList();
                            return new AuctionPage(
                                    items,
                                    rows.size() > size
                                            ? OptionalLong.of(items.getLast().id())
                                            : OptionalLong.empty(),
                                    result.featured().stream()
                                            .map(
                                                    r ->
                                                            new AuctionPage.Featured(
                                                                    r.withIcon(),
                                                                    result.picks()
                                                                            .getOrDefault(
                                                                                    r.id(), 0)))
                                            .toList(),
                                    result.refreshAt());
                        },
                        tasks.main());
    }

    @Override
    public CompletableFuture<Optional<AuctionTrades>> trades(long listingId, int days) {
        var snapshot = api.content().snapshot();
        var ids = new java.util.HashSet<String>();
        snapshot.ids("fish").forEach(id -> ids.add(id.toString()));
        snapshot.all(ItemDef.TYPE)
                .forEach(
                        (id, def) -> {
                            if (def.tradeable()) ids.add(id.toString());
                        });
        record Detail(AuctionTrades trades, Row row) {}
        return api.database()
                .async(
                        c -> {
                            var trades = AuctionTradeQuery.read(c, listingId, days, ids);
                            if (trades.isEmpty()) return Optional.<Detail>empty();
                            var data = trades.get();
                            return AuctionListings.active(c, listingId, false)
                                    .filter(row -> row.itemId().equals(data.itemId()))
                                    .map(row -> new Detail(data, row));
                        })
                .thenApplyAsync(
                        result ->
                                result.map(
                                        detail -> {
                                            try {
                                                return detail.trades()
                                                        .withLore(
                                                                AuctionLore.read(
                                                                        api,
                                                                        snapshot,
                                                                        detail.row()));
                                            } catch (RuntimeException ignored) {
                                                // A legacy escrow stack may not decode. Keep the
                                                // sale statistics usable.
                                                return detail.trades();
                                            }
                                        }),
                        tasks.main());
    }

    @Override
    public CompletableFuture<OptionalLong> lowestPrice(String itemId) {
        return listings.lowestPrice(itemId);
    }

    @Override
    public CompletableFuture<Integer> activeCount(UUID seller) {
        return listings.activeCount(seller);
    }

    // ------------------------------------------------------------------ Screens

    /** /경매 [category] · /경매 검색 · /경매 내목록. Main thread. */
    public void open(
            Player player, String category, @Nullable String search, boolean mine, int page) {
        menu.open(player, category, search, mine, page);
    }

    void askPrice(Player player) {
        lister.askPrice(player, () -> menu.open(player, AuctionMenu.ALL));
    }

    void askSearch(Player player) {
        menu.askSearch(player, AuctionMenu.ALL);
    }

    void open(Player player, AuctionMenu.View view) {
        menu.open(player, view);
    }

    void history(Player player) {
        menu.history(player);
    }

    // ------------------------------------------------------------------ Buying

    void buy(Player player, Row shown) {
        if (refuse(player)) {
            return;
        }
        var _ = settlement.buy(player, shown);
    }

    @Override
    public CompletableFuture<TradeResult> buy(Player player, long listingId) {
        if (refuse(player)) {
            return refused();
        }
        return listings.row(listingId)
                .thenCompose(
                        row -> {
                            if (row.isEmpty()) {
                                if (player.isOnline()) {
                                    api.messages().send(player, "economy.auction.gone");
                                }
                                return CompletableFuture.completedFuture(
                                        TradeResult.of(TradeResult.Status.GONE));
                            }
                            if (!player.isOnline()) {
                                return CompletableFuture.completedFuture(
                                        TradeResult.of(TradeResult.Status.FAILED));
                            }
                            return settlement.buy(player, row.get());
                        });
    }

    @Override
    public CompletableFuture<TradeResult> listHeld(Player player, long price) {
        if (refuse(player)) {
            return refused();
        }
        return lister.listNow(player, price);
    }

    @Override
    public CompletableFuture<Optional<AuctionListingInfo>> listing(long listingId) {
        return listings.row(listingId).thenApply(r -> r.map(Row::info));
    }

    // ------------------------------------------------------------------ Cancellation and expiry

    /** Cancellation by the seller (within the harbor trading area, listing fee not refunded). */
    void cancel(Player player, long id) {
        if (refuse(player)) {
            return;
        }
        returns.cancel(player, id);
    }

    /** Admin forced cancellation: the item goes to the seller's mailbox. */
    public CompletableFuture<Boolean> adminCancel(long id) {
        return returns.adminCancel(id);
    }

    /**
     * Virtual thread: marks overdue auctions EXPIRED and returns them to the sellers (only the one
     * server that acquires the lock).
     */
    void expireDue() {
        returns.expireDue();
    }

    /** Admin: active auctions of that player (by name). */
    CompletableFuture<List<Row>> listingsOf(UUID seller) {
        return page("all", null, seller, 0);
    }

    static String describe(Row row) {
        return "#"
                + row.id()
                + " "
                + row.itemName()
                + " x"
                + row.amount()
                + " "
                + row.price()
                + "G";
    }
}
