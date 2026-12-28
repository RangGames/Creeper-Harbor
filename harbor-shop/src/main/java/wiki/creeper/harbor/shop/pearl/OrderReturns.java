package wiki.creeper.harbor.shop.pearl;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.shop.data.ShopRepository;

/** Every state transition is serialized by the same wallet lock as checkout. */
public final class OrderReturns {
    private OrderReturns() {}

    public record Receipt(UUID order, String target, long price, Instant expires, Instant bought) {}

    public record Options(boolean newest, boolean alerts) {}

    public record Page(List<Receipt> items, Options options) {}

    private static final String ELIGIBLE =
            """
 FROM shop_return_window w JOIN shop_order o ON o.order_id=w.order_id AND o.uuid=w.uuid
 JOIN pearl_wallet p ON p.uuid=w.uuid
 WHERE w.uuid=? AND w.used_at IS NULL AND w.returned_at IS NULL
 AND w.expires_at>CURRENT_TIMESTAMP(3) AND o.pearls>0 AND o.recipient IS NULL
 AND o.kind IN ('COSMETIC','BUNDLE') AND p.debt=0
 AND NOT EXISTS (SELECT 1 FROM shop_flags f WHERE f.uuid=w.uuid AND f.locked=1)
 AND w.item_count>0 AND w.item_count=(
 SELECT COUNT(*) FROM cosmetics_owned c WHERE c.uuid=o.uuid AND c.ref_id=CONCAT('order:',o.order_id)
 AND c.source=IF(o.kind='BUNDLE','BUNDLE','SHOP') AND c.dye IS NULL
 AND NOT EXISTS (SELECT 1 FROM cosmetics_equipped e WHERE e.uuid=c.uuid AND e.cosmetic_id=c.cosmetic_id))
 AND NOT EXISTS (SELECT 1 FROM shop_return_lot t JOIN pearl_lot l ON l.lot_id=t.lot_id
 JOIN purchases u ON u.tx_id=l.source_ref AND u.uuid=l.uuid
 WHERE t.order_id=o.order_id AND u.state IN ('REFUNDED','CHARGEBACK','HELD'))
 """;

    private static ShopReject rejected() {
        return new ShopReject("shop.returns.unavailable");
    }

    public static void record(Connection c, UUID player, UUID id, int count, int days)
            throws SQLException {
        if (days <= 0 || count <= 0) return;
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO shop_return_window(order_id,uuid,expires_at,item_count) SELECT order_id,uuid,TIMESTAMPADD(DAY,?,created_at),? FROM shop_order WHERE order_id=? AND uuid=? AND pearls>0 AND kind IN ('COSMETIC','BUNDLE') AND recipient IS NULL")) {
            ps.setInt(1, days);
            ps.setInt(2, count);
            ps.setString(3, id.toString());
            ps.setString(4, player.toString());
            ps.executeUpdate();
        }
    }

    static void remember(Connection c, UUID id, List<PearlLots.Take> takes) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO shop_return_lot(order_id,lot_id,amount) VALUES (?,?,?)")) {
            for (var part : takes) {
                ps.setString(1, id.toString());
                ps.setLong(2, part.lotId());
                ps.setLong(3, part.amount());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    static long restore(Connection c, UUID owner, UUID order, long price) throws SQLException {
        long paid = 0, total = 0;
        try (var select =
                        c.prepareStatement(
                                "SELECT t.lot_id,t.amount,l.paid FROM shop_return_lot t JOIN pearl_lot l ON l.lot_id=t.lot_id WHERE t.order_id=? AND l.uuid=? ORDER BY t.lot_id FOR UPDATE");
                var update =
                        c.prepareStatement(
                                "UPDATE pearl_lot SET remaining=remaining+? WHERE lot_id=? AND uuid=? AND remaining<=amount-?")) {
            select.setString(1, order.toString());
            select.setString(2, owner.toString());
            try (var r = select.executeQuery()) {
                while (r.next()) {
                    long n = r.getLong(2);
                    if (n <= 0) throw rejected();
                    update.setLong(1, n);
                    update.setLong(2, r.getLong(1));
                    update.setString(3, owner.toString());
                    update.setLong(4, n);
                    if (update.executeUpdate() != 1) throw rejected();
                    total = Math.addExact(total, n);
                    if (r.getBoolean(3)) paid = Math.addExact(paid, n);
                }
            }
        }
        if (total != price) throw rejected();
        return paid;
    }

    public static Page list(Connection c, UUID player) throws SQLException {
        Options options = new Options(false, true);
        try (var p =
                c.prepareStatement(
                        "SELECT newest, alerts FROM shop_return_settings WHERE uuid=?")) {
            p.setString(1, player.toString());
            try (var rs = p.executeQuery()) {
                if (rs.next()) options = new Options(rs.getBoolean(1), rs.getBoolean(2));
            }
        }
        var items = new ArrayList<Receipt>();
        try (var p =
                c.prepareStatement(
                        "SELECT o.order_id,o.target,o.pearls,w.expires_at,o.created_at "
                                + ELIGIBLE
                                + " ORDER BY w.expires_at,o.order_id")) {
            p.setString(1, player.toString());
            try (var r = p.executeQuery()) {
                while (r.next())
                    items.add(
                            new Receipt(
                                    UUID.fromString(r.getString(1)),
                                    r.getString(2),
                                    r.getLong(3),
                                    r.getTimestamp(4).toInstant(),
                                    r.getTimestamp(5).toInstant()));
            }
        }
        if (options.newest())
            items.sort(java.util.Comparator.comparing(Receipt::bought).reversed());
        return new Page(List.copyOf(items), options);
    }

    public static void settings(Connection c, UUID player, Options opt) throws SQLException {
        try (var p =
                c.prepareStatement(
                        "INSERT INTO shop_return_settings(uuid,newest,alerts) VALUES(?,?,?) ON DUPLICATE KEY UPDATE newest=VALUES(newest),alerts=VALUES(alerts)")) {
            p.setString(1, player.toString());
            p.setBoolean(2, opt.newest());
            p.setBoolean(3, opt.alerts());
            p.executeUpdate();
        }
    }

    public static boolean use(Connection c, UUID player, HarborId cosmetic) throws SQLException {
        ShopRepository.lockWallet(c, player);
        if (!ShopRepository.ownsRow(c, player, cosmetic)) return false;
        try (var p =
                c.prepareStatement(
                        "UPDATE shop_return_window w JOIN cosmetics_owned c ON c.uuid=w.uuid AND c.ref_id=CONCAT('order:',w.order_id) SET w.used_at=CURRENT_TIMESTAMP(3) WHERE w.uuid=? AND c.cosmetic_id=? AND w.used_at IS NULL AND w.returned_at IS NULL")) {
            p.setString(1, player.toString());
            p.setString(2, cosmetic.toString());
            p.executeUpdate();
        }
        return true;
    }

    public static long withdraw(PearlTx tx, UUID player, UUID order) throws SQLException {
        var c = tx.connection();
        if (ShopRepository.lockDebt(c, player) != 0) throw rejected();
        tx.requireUnlocked(player);
        long price;
        int count;
        try (var p =
                c.prepareStatement(
                        "SELECT o.pearls,w.item_count "
                                + ELIGIBLE
                                + " AND w.order_id=? FOR UPDATE")) {
            p.setString(1, player.toString());
            p.setString(2, order.toString());
            try (var r = p.executeQuery()) {
                if (!r.next()) throw rejected();
                price = r.getLong(1);
                count = r.getInt(2);
            }
        }
        try (var p =
                c.prepareStatement(
                        "UPDATE shop_return_window SET returned_at=CURRENT_TIMESTAMP(3) WHERE order_id=? AND uuid=? AND used_at IS NULL AND returned_at IS NULL AND expires_at>CURRENT_TIMESTAMP(3)")) {
            p.setString(1, order.toString());
            p.setString(2, player.toString());
            if (p.executeUpdate() != 1) throw rejected();
        }
        try (var p =
                c.prepareStatement(
                        "DELETE FROM cosmetics_owned WHERE uuid=? AND ref_id=? AND source IN ('SHOP','BUNDLE') AND dye IS NULL")) {
            p.setString(1, player.toString());
            p.setString(2, "order:" + order);
            if (p.executeUpdate() != count) throw rejected();
        }
        tx.restore(player, order, price);
        return price;
    }
}
