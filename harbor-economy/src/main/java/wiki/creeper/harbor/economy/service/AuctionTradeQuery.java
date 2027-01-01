package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import wiki.creeper.harbor.economy.api.AuctionTrades;

/** Read only completed, non-held sales. Never deserialize escrow items during HTTP reads. */
final class AuctionTradeQuery {
    private AuctionTradeQuery() {}

    // The repair kit is a consumable listed under gear. ShipRepairKit uses the ID alone.
    static boolean requiresVariant(String item, String category) {
        return category.equals("fish")
                || (category.equals("gear") && !item.equals("harbor:item/boat/repair_kit"));
    }

    private static final String SALES =
            " FROM auction_listing l JOIN auction_sale s ON s.listing_id=l.id"
                    + " WHERE l.item_id=? AND l.trade_variant <=> ? AND l.state='SOLD'"
                    + " AND s.held=0 AND l.amount>0 AND s.price>0"
                    + " AND s.sold_at>FROM_UNIXTIME(?/1000.0) AND s.sold_at<=FROM_UNIXTIME(?/1000.0)";

    static Optional<AuctionTrades> read(Connection c, long id, int days, Set<String> publicItems)
            throws SQLException {
        if (days != 7 && days != 30) throw new IllegalArgumentException("days");
        String item;
        String category;
        String variant;
        long now;
        try (var ps =
                c.prepareStatement(
                        "SELECT item_id,category,COALESCE(trade_variant,''),UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3))*1000"
                                + " FROM auction_listing WHERE id=? AND state='ACTIVE' AND expires_at>CURRENT_TIMESTAMP(3)")) {
            ps.setLong(1, id);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                item = rs.getString(1);
                if (!publicItems.contains(item)) return Optional.empty();
                category = rs.getString(2);
                variant = rs.getString(3);
                now = rs.getLong(4);
            }
        }
        Instant at = Instant.ofEpochMilli(now);
        if (variant.isEmpty() && requiresVariant(item, category)) {
            return Optional.of(new AuctionTrades(item, at, days, false, List.of(), List.of()));
        }
        List<AuctionTrades.Sale> sales = new ArrayList<>();
        try (var ps =
                c.prepareStatement(
                        "SELECT UNIX_TIMESTAMP(s.sold_at)*1000,l.amount,s.price"
                                + SALES
                                + " ORDER BY s.sold_at DESC,s.listing_id DESC LIMIT 20")) {
            bind(ps, 1, item, variant, days, now);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    sales.add(
                            new AuctionTrades.Sale(
                                    Instant.ofEpochMilli(rs.getLong(1)),
                                    rs.getInt(2),
                                    rs.getLong(3)));
                }
            }
        }
        List<AuctionTrades.Bucket> series = new ArrayList<>();
        try (var ps =
                c.prepareStatement(
                        "SELECT ((? - CAST(UNIX_TIMESTAMP(s.sold_at)*1000 AS SIGNED)) DIV 86400000) AS age_days,"
                                + " COUNT(*),SUM(l.amount),SUM(s.price),ROUND(MIN(s.price*100.0/l.amount)),"
                                + " ROUND(MAX(s.price*100.0/l.amount))"
                                + SALES
                                + " GROUP BY age_days ORDER BY age_days DESC")) {
            ps.setLong(1, now);
            bind(ps, 2, item, variant, days, now);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    series.add(
                            new AuctionTrades.Bucket(
                                    rs.getInt(1),
                                    rs.getLong(2),
                                    rs.getLong(3),
                                    rs.getLong(4),
                                    rs.getLong(5),
                                    rs.getLong(6)));
                }
            }
        }
        return Optional.of(
                new AuctionTrades(item, at, days, true, List.copyOf(sales), List.copyOf(series)));
    }

    private static void bind(
            PreparedStatement ps, int i, String item, String variant, int days, long now)
            throws SQLException {
        ps.setString(i++, item);
        if (variant.isEmpty()) ps.setNull(i++, java.sql.Types.VARCHAR);
        else ps.setString(i++, variant);
        ps.setLong(i++, now - days * 86_400_000L);
        ps.setLong(i, now);
    }
}
