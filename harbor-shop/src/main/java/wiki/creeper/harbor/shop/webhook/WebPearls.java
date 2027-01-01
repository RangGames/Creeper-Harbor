package wiki.creeper.harbor.shop.webhook;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.shop.data.NoticeRepository;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlLedger;
import wiki.creeper.harbor.shop.pearl.PearlTx;

/** Private server-to-server settlement. The authenticated website verifies payment first. */
public final class WebPearls {
    private WebPearls() {}

    public record Request(UUID player, UUID order, String payment, long won) {
        public Request {
            if (!payment.matches(
                            "(gr_[a-zA-Z0-9_-]{8}|payapp:[1-9][0-9]{0,29}|bank:[a-z0-9_-]{1,48})")
                    || won <= 0
                    || won % 10 != 0) throw new IllegalArgumentException();
        }

        String ref() {
            return "web:" + order;
        }
    }

    public record Receipt(String state, long pearls, long remaining, boolean spent, long balance) {}

    public static Receipt execute(PearlTx tx, String action, Request r) throws SQLException {
        Connection c = tx.connection();
        UUID player = r.player();
        String ref = r.ref();
        if ("grant".equals(action)) {
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO web_pearl_receipt(order_id,payment,uuid,amount_krw) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE order_id=order_id")) {
                ps.setString(1, r.order().toString());
                ps.setString(2, r.payment());
                ps.setString(3, player.toString());
                ps.setLong(4, r.won());
                ps.executeUpdate();
            }
        }
        try (var ps =
                c.prepareStatement(
                        "SELECT payment,uuid,amount_krw FROM web_pearl_receipt WHERE order_id=? FOR UPDATE")) {
            ps.setString(1, r.order().toString());
            try (var row = ps.executeQuery()) {
                if (!row.next()
                        || !r.payment().equals(row.getString(1))
                        || !player.toString().equals(row.getString(2))
                        || r.won() != row.getLong(3)) throw new IllegalArgumentException();
            }
        }
        long count = r.won() / 10;
        String state = PurchaseSql.purchaseState(c, ref).orElse("NEW");
        if ("NEW".equals(state)) {
            if (!"grant".equals(action)) throw new IllegalArgumentException();
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO purchases(tx_id,uuid,product,kind,amount_krw,pearls,state) VALUES(?,?,'web:pearls','pearls',?,?,'GRANTED')")) {
                ps.setString(1, ref);
                ps.setString(2, player.toString());
                ps.setLong(3, r.won());
                ps.setLong(4, count);
                ps.executeUpdate();
            }
            PaymentProcessor.credit(tx, player, count, LedgerReason.TOPUP, ref, ref);
            NoticeRepository.insertNotice(c, player, "PEARLS", count, ref);
            state = "GRANTED";
        }
        ShopRepository.lockDebt(c, player);
        long left;
        long lot;
        boolean spent;
        boolean held;
        try (var ps =
                c.prepareStatement(
                        "SELECT l.lot_id,l.remaining,p.spent,p.refund_hold FROM pearl_lot l JOIN pearl_payment p USING(uuid,payment_ref) WHERE l.uuid=? AND l.source_ref=? FOR UPDATE")) {
            ps.setString(1, player.toString());
            ps.setString(2, ref);
            try (var row = ps.executeQuery()) {
                if (!row.next()) throw new SQLException("Missing payment lot");
                lot = row.getLong(1);
                left = row.getLong(2);
                spent = row.getBoolean(3);
                held = row.getBoolean(4);
            }
        }
        if ("hold".equals(action) || "release".equals(action) || "refunded".equals(action)) {
            if (!("REFUNDED".equals(state) && "refunded".equals(action))) {
                if (!"GRANTED".equals(state) || spent || left != count)
                    throw new IllegalArgumentException();
                if ("refunded".equals(action)) {
                    if (!held) throw new IllegalArgumentException();
                    tx.apply(
                            new PearlLedger.Change(
                                    player,
                                    -count,
                                    LedgerReason.REFUND_REVERSAL,
                                    "refund:" + ref,
                                    false,
                                    null,
                                    lot));
                    PurchaseSql.setState(c, ref, "REFUNDED", null);
                    state = "REFUNDED";
                    left = 0;
                }
                boolean nextHold = "hold".equals(action);
                if (held != nextHold) {
                    NoticeRepository.replaceWebNotice(
                            c,
                            player,
                            ref,
                            count,
                            nextHold
                                    ? "WEB_HELD"
                                    : "refunded".equals(action) ? "WEB_REFUND" : "WEB_RELEASE");
                }
                held = nextHold;
                try (var ps =
                        c.prepareStatement(
                                "UPDATE pearl_payment SET refund_hold=? WHERE uuid=? AND payment_ref=?")) {
                    ps.setBoolean(1, held);
                    ps.setString(2, player.toString());
                    ps.setString(3, ref);
                    ps.executeUpdate();
                }
            }
        } else if (!"grant".equals(action) && !"status".equals(action))
            throw new IllegalArgumentException();
        return new Receipt(
                held ? "HELD" : state,
                count,
                left,
                spent,
                ShopRepository.wallet(c, player).total());
    }
}
