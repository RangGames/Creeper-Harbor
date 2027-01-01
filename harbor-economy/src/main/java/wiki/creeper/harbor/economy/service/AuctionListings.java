package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;

/**
 * Auction row queries (list pages, lowest price, listing count) and the first-page cache per
 * category. Writers clear the cache with {@link #invalidate()} when done.
 */
final class AuctionListings {

    private record CachedPage(Instant at, ListingPage page) {}

    // Apply the filter before pagination. Sellers retain access to their own cancellations.
    private void publicFish(StringBuilder sql, List<String> args) {
        var fish = api.content().snapshot().ids("fish");
        if (fish.isEmpty()) {
            sql.append(" AND category <> 'fish'");
            return;
        }
        sql.append(" AND (category <> 'fish' OR item_id IN (")
                .append(String.join(",", java.util.Collections.nCopies(fish.size(), "?")))
                .append("))");
        fish.forEach(id -> args.add(id.toString()));
    }

    /**
     * Price reference before listing (proposed). All values are per unit.
     *
     * @param lowestUnit lowest price among current listings
     * @param averageUnit sale average over the last days days
     * @param sold number of sales over the last days days
     */
    record PriceInfo(OptionalLong lowestUnit, OptionalLong averageUnit, int sold, int days) {}

    /**
     * One line of my trade history (proposed).
     *
     * @param sold true if I sold it, false if I bought it
     * @param fee sale fee (sales only)
     */
    record HistoryRow(
            String itemName,
            int amount,
            long price,
            long fee,
            boolean held,
            Instant soldAt,
            boolean sold) {}

    static final int PAGE = 45;
    // Epoch milliseconds preserve TIMESTAMP instants even when JDBC and MariaDB use different
    // zones.
    static final String COLUMNS =
            "id, seller, seller_name, item_uuid, item_id, item_name, category, grade, trap_src, item_data,"
                    + " amount, price, ref_price, sale_fee_rate,"
                    + " UNIX_TIMESTAMP(expires_at) * 1000, UNIX_TIMESTAMP(created_at) * 1000";

    private final HarborApi api;
    private final Tasks tasks;
    private final AuctionHouse house;
    private final Map<String, CachedPage> cache = new ConcurrentHashMap<>();

    AuctionListings(HarborApi api, Tasks tasks, AuctionHouse house) {
        this.api = api;
        this.tasks = tasks;
        this.house = house;
    }

    void invalidate() {
        cache.clear();
    }

    static Row row(ResultSet rs) throws SQLException {
        String uid = rs.getString(4);
        return new Row(
                rs.getLong(1),
                UUID.fromString(rs.getString(2)),
                rs.getString(3),
                uid == null ? null : UUID.fromString(uid),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getString(8),
                rs.getBoolean(9),
                Base64.getEncoder().encodeToString(rs.getBytes(10)),
                rs.getInt(11),
                rs.getLong(12),
                rs.getLong(13),
                rs.getDouble(14),
                Instant.ofEpochMilli(rs.getLong(15)),
                Instant.ofEpochMilli(rs.getLong(16)));
    }

    /**
     * One page of active listings (read on a virtual thread, completed on the main thread). The
     * first page per category is cached for 30 seconds.
     *
     * @param search name search term (null for none)
     * @param seller restrict to a seller (null for all)
     */
    CompletableFuture<List<Row>> page(
            String category, @Nullable String search, @Nullable UUID seller, int page) {
        return page(category, search, seller, page, AuctionSort.LATEST, PAGE)
                .thenApply(ListingPage::rows);
    }

    record ListingPage(List<Row> rows, int page, int pages, Map<Long, Integer> picks) {}

    /**
     * A list with a given sort and page size. Only the first page with newest-first order and the
     * default page size is cached.
     *
     * @param size page size (1 to PAGE)
     */
    CompletableFuture<ListingPage> page(
            String category,
            @Nullable String search,
            @Nullable UUID seller,
            int page,
            AuctionSort sort,
            int size) {
        int limit = Math.clamp(size, 1, PAGE);
        boolean cacheable =
                search == null
                        && seller == null
                        && page == 0
                        && sort == AuctionSort.LATEST
                        && limit == PAGE;
        if (cacheable) {
            CachedPage cached = cache.get(category);
            Instant now = Instant.now();
            if (cached != null
                    && cached.at().getEpochSecond() / AuctionPass.SECONDS
                            == now.getEpochSecond() / AuctionPass.SECONDS
                    && cached.page().rows().stream().allMatch(r -> r.expiresAt().isAfter(now))
                    && Duration.between(cached.at(), now).toSeconds()
                            < house.balance().auctionCacheSeconds()) {
                return CompletableFuture.completedFuture(cached.page());
            }
        }
        int season = api.infra().season().value();
        StringBuilder sql = new StringBuilder(" FROM auction_listing WHERE state = 'ACTIVE'");
        List<String> args = new ArrayList<>();
        if (seller == null) {
            sql.append(" AND expires_at > CURRENT_TIMESTAMP(3)");
            publicFish(sql, args);
        } else {
            sql.append(" AND seller = ?");
            args.add(seller.toString());
        }
        if (!category.equals("all")) {
            sql.append(" AND category = ?");
            args.add(category);
        }
        if (search != null) {
            sql.append(" AND item_name LIKE ? ESCAPE '!'");
            args.add("%" + search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        return api.database()
                .async(
                        c -> {
                            // Only the GUI displays totals. Reuse the same predicate without
                            // sorting item blobs.
                            int pages = 1;
                            int shown = Math.max(page, 0);
                            if (limit != PAGE) {
                                try (PreparedStatement count =
                                        c.prepareStatement("SELECT COUNT(*)" + sql)) {
                                    for (int i = 0; i < args.size(); i++)
                                        count.setString(i + 1, args.get(i));
                                    try (ResultSet rs = count.executeQuery()) {
                                        rs.next();
                                        pages = Math.max(1, Math.ceilDiv(rs.getInt(1), limit));
                                        shown = Math.min(shown, pages - 1);
                                    }
                                }
                            }
                            var picks =
                                    seller == null && sort == AuctionSort.LATEST
                                            ? AuctionPass.select(
                                                    c,
                                                    season,
                                                    sql.toString(),
                                                    args,
                                                    Instant.now().getEpochSecond()
                                                            / AuctionPass.SECONDS)
                                            : Map.<Long, Integer>of();
                            String query =
                                    "SELECT "
                                            + COLUMNS
                                            + sql
                                            + " ORDER BY "
                                            + AuctionPass.order(picks)
                                            + sort.orderBy()
                                            + " LIMIT ? OFFSET ?";
                            List<Row> rows = new ArrayList<>();
                            try (PreparedStatement ps = c.prepareStatement(query)) {
                                for (int i = 0; i < args.size(); i++)
                                    ps.setString(i + 1, args.get(i));
                                ps.setInt(args.size() + 1, limit);
                                ps.setLong(args.size() + 2, (long) shown * limit);
                                try (ResultSet rs = ps.executeQuery()) {
                                    while (rs.next()) rows.add(row(rs));
                                }
                            }
                            return new ListingPage(List.copyOf(rows), shown, pages, picks);
                        })
                .thenApplyAsync(
                        result -> {
                            if (cacheable)
                                cache.put(category, new CachedPage(Instant.now(), result));
                            return result;
                        },
                        tasks.main());
    }

    record WebRows(List<Row> rows, List<Row> featured, Map<Long, Integer> picks, long refreshAt) {}

    // Keep the regular keyset independent of the rotation so a new window cannot skip a listing.
    CompletableFuture<WebRows> after(String category, long cursor, int limit) {
        var filter =
                new StringBuilder(
                        " FROM auction_listing WHERE state = 'ACTIVE' AND expires_at > CURRENT_TIMESTAMP(3)");
        var args = new ArrayList<String>();
        publicFish(filter, args);
        if (!category.equals("all")) {
            filter.append(" AND category = ?");
            args.add(category);
        }
        int season = api.infra().season().value();
        return api.database()
                .async(
                        c -> {
                            long window = Instant.now().getEpochSecond() / AuctionPass.SECONDS;
                            var picks =
                                    cursor == 0
                                            ? AuctionPass.select(
                                                    c, season, filter.toString(), args, window)
                                            : Map.<Long, Integer>of();
                            String sql = "SELECT " + COLUMNS + filter;
                            List<Row> featured = List.of();
                            if (!picks.isEmpty()) {
                                String ids =
                                        String.join(
                                                ",",
                                                picks.keySet().stream()
                                                        .map(String::valueOf)
                                                        .toList());
                                featured =
                                        readRows(
                                                c,
                                                sql
                                                        + " AND id IN ("
                                                        + ids
                                                        + ") ORDER BY FIELD(id,"
                                                        + ids
                                                        + ")",
                                                args,
                                                0,
                                                6);
                            }
                            var rows =
                                    readRows(
                                            c,
                                            sql
                                                    + (cursor > 0 ? " AND id < ?" : "")
                                                    + " ORDER BY id DESC",
                                            args,
                                            cursor,
                                            limit);
                            return new WebRows(
                                    rows,
                                    featured,
                                    picks,
                                    cursor == 0 ? (window + 1) * AuctionPass.SECONDS : 0);
                        });
    }

    private static List<Row> readRows(
            Connection c, String query, List<String> args, long cursor, int limit)
            throws SQLException {
        var rows = new ArrayList<Row>();
        try (var ps = c.prepareStatement(query + " LIMIT ?")) {
            int i = 1;
            for (String arg : args) ps.setString(i++, arg);
            if (cursor > 0) ps.setLong(i++, cursor);
            ps.setInt(i, limit);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) rows.add(row(rs));
            }
        }
        return List.copyOf(rows);
    }

    /** One active, unexpired listing by ID (read on a virtual thread, completed on main). */
    CompletableFuture<Optional<Row>> row(long id) {
        return api.database().async(c -> active(c, id, false)).thenApplyAsync(v -> v, tasks.main());
    }

    static Optional<Row> active(Connection c, long id, boolean lock) throws SQLException {
        String sql =
                "SELECT "
                        + COLUMNS
                        + " FROM auction_listing WHERE id = ? AND state = 'ACTIVE'"
                        + " AND expires_at > CURRENT_TIMESTAMP(3)"
                        + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(row(rs)) : Optional.empty();
            }
        }
    }

    CompletableFuture<OptionalLong> lowestPrice(String itemId) {
        return api.database()
                .async(
                        c -> {
                            try (PreparedStatement ps =
                                    c.prepareStatement(
                                            "SELECT MIN(price) FROM auction_listing WHERE state = 'ACTIVE' AND item_id = ?"
                                                    + " AND expires_at > CURRENT_TIMESTAMP(3)")) {
                                ps.setString(1, itemId);
                                try (ResultSet rs = ps.executeQuery()) {
                                    if (rs.next()) {
                                        long v = rs.getLong(1);
                                        return rs.wasNull()
                                                ? OptionalLong.empty()
                                                : OptionalLong.of(v);
                                    }
                                    return OptionalLong.empty();
                                }
                            }
                        })
                .thenApplyAsync(v -> v, tasks.main());
    }

    /**
     * Reference prices before listing (lowest unit price · sale average over the last days days).
     * Completes on the main thread.
     */
    CompletableFuture<PriceInfo> priceInfo(String itemId, int days) {
        return api.database()
                .async(c -> priceInfo(c, itemId, days))
                .thenApplyAsync(v -> v, tasks.main());
    }

    static PriceInfo priceInfo(Connection c, String itemId, int days) throws SQLException {
        int d = Math.clamp(days, 1, 90);
        OptionalLong lowest = OptionalLong.empty();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT MIN(FLOOR(price / amount)) FROM auction_listing"
                                + " WHERE state = 'ACTIVE' AND item_id = ? AND expires_at > CURRENT_TIMESTAMP(3)")) {
            ps.setString(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long v = rs.getLong(1);
                    lowest = rs.wasNull() ? OptionalLong.empty() : OptionalLong.of(v);
                }
            }
        }
        OptionalLong average = OptionalLong.empty();
        int sold = 0;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT AVG(s.price / l.amount), COUNT(*) FROM auction_sale s"
                                + " JOIN auction_listing l ON l.id = s.listing_id"
                                + " WHERE l.item_id = ? AND s.sold_at > CURRENT_TIMESTAMP(3) - INTERVAL ? DAY")) {
            ps.setString(1, itemId);
            ps.setInt(2, d);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    double v = rs.getDouble(1);
                    boolean none = rs.wasNull();
                    sold = rs.getInt(2);
                    average =
                            none || sold == 0
                                    ? OptionalLong.empty()
                                    : OptionalLong.of(Math.round(v));
                }
            }
        }
        return new PriceInfo(lowest, average, sold, d);
    }

    /**
     * My recent trades (sold or bought, newest first). Completes on the main thread.
     *
     * @param sold true for sold (seller), false for bought (buyer)
     */
    CompletableFuture<List<HistoryRow>> history(UUID player, boolean sold, int limit) {
        return api.database()
                .async(c -> history(c, player, sold, limit))
                .thenApplyAsync(v -> v, tasks.main());
    }

    static List<HistoryRow> history(Connection c, UUID player, boolean sold, int limit)
            throws SQLException {
        String who = sold ? "s.seller" : "s.buyer";
        // Keep the original verdict for audit, but show only holds that are still outstanding.
        String sql =
                "SELECT l.item_name, l.amount, s.price, s.fee,"
                        + " s.held AND EXISTS(SELECT 1 FROM mailbox m WHERE m.uuid = s.seller"
                        + " AND m.source = 'auction_hold' AND m.ref_id = CONCAT('auction:', s.listing_id)"
                        + " AND m.state = 'HELD'), UNIX_TIMESTAMP(s.sold_at) * 1000 FROM auction_sale s"
                        + " JOIN auction_listing l ON l.id = s.listing_id WHERE "
                        + who
                        + " = ? ORDER BY s.sold_at DESC, s.listing_id DESC LIMIT ?";
        List<HistoryRow> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, player.toString());
            ps.setInt(2, Math.clamp(limit, 1, PAGE));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(
                            new HistoryRow(
                                    rs.getString(1),
                                    rs.getInt(2),
                                    rs.getLong(3),
                                    rs.getLong(4),
                                    rs.getBoolean(5),
                                    Instant.ofEpochMilli(rs.getLong(6)),
                                    sold));
                }
            }
        }
        return List.copyOf(rows);
    }

    CompletableFuture<Integer> activeCount(UUID seller) {
        return api.database()
                .async(c -> activeCount(c, seller))
                .thenApplyAsync(v -> v, tasks.main());
    }

    static int activeCount(Connection c, UUID seller) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT COUNT(*) FROM auction_listing WHERE seller = ? AND state = 'ACTIVE'"
                                + " AND expires_at > CURRENT_TIMESTAMP(3)")) {
            ps.setString(1, seller.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
