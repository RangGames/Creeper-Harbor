package wiki.creeper.harbor.shop.webhook;

import com.google.gson.JsonObject;
import java.sql.SQLException;
import wiki.creeper.harbor.shop.pearl.PearlTx;

/** A receipt owns exactly one active refund attempt. Replay only committed outcomes. */
record SiteRefund(SiteGrants.Grant grant, int attempt, String action) {
    static SiteRefund parse(JsonObject json) {
        String n = json.get("attempt").getAsString();
        String action = json.get("action").getAsString();
        if (!n.matches("[1-9][0-9]{0,8}") || !action.matches("hold|release|refunded"))
            throw new IllegalArgumentException();
        return new SiteRefund(SiteGrants.Grant.parse(json), Integer.parseInt(n), action);
    }

    record Outcome(String result, boolean recoveredNow) {}

    Outcome apply(PearlTx tx) throws SQLException {
        var r = grant.request();
        var current = WebPearls.execute(tx, "status", r);
        var c = tx.connection();
        int last;
        String previous;
        try (var ps =
                c.prepareStatement(
                        "SELECT w.refund_attempt,w.refund_result,p.detail FROM web_pearl_receipt w JOIN purchases p ON p.tx_id=? WHERE w.order_id=? FOR UPDATE")) {
            ps.setString(1, r.ref());
            ps.setString(2, r.order().toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || !("DELIVERED " + grant.order()).equals(rs.getString(3)))
                    throw new IllegalStateException();
                last = rs.getInt(1);
                previous = rs.getString(2);
            }
        }
        String result;
        if ("hold".equals(action)) {
            if (last == attempt
                    && (("held".equals(previous) && "HELD".equals(current.state()))
                            || "spent".equals(previous))) return new Outcome(previous, false);
            if (last + 1 != attempt
                    || !("none".equals(previous) || "released".equals(previous))
                    || !"GRANTED".equals(current.state())) throw new IllegalStateException();
            if (current.spent() || current.remaining() != current.pearls()) result = "spent";
            else {
                WebPearls.execute(tx, "hold", r);
                result = "held";
            }
        } else {
            if (last != attempt) throw new IllegalStateException();
            result = "release".equals(action) ? "released" : "recovered";
            if (result.equals(previous)) return new Outcome(result, false);
            if (!"held".equals(previous) || !"HELD".equals(current.state()))
                throw new IllegalStateException();
            WebPearls.execute(tx, action, r);
        }
        try (var ps =
                c.prepareStatement(
                        "UPDATE web_pearl_receipt SET refund_attempt=?,refund_result=? WHERE order_id=?")) {
            ps.setInt(1, attempt);
            ps.setString(2, result);
            ps.setString(3, r.order().toString());
            if (ps.executeUpdate() != 1) throw new SQLException("Missing refund receipt");
        }
        return new Outcome(result, "recovered".equals(result));
    }
}
