package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.item.FishLedger;

/** A unique ledger entry and its auction mail must change hands in the same transaction. */
final class AuctionCustody {
    private AuctionCustody() {}

    static boolean move(
            Connection c,
            UUID uid,
            String itemId,
            int amount,
            int season,
            FishLedger.State expected,
            FishLedger.State next)
            throws SQLException {
        if (amount != 1) {
            return false;
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT COALESCE(fish_id, item_id) FROM fish_ledger WHERE item_uuid = ? AND season = ? FOR UPDATE")) {
            ps.setString(1, uid.toString());
            ps.setInt(2, season);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || !itemId.equals(rs.getString(1))) {
                    return false;
                }
            }
        }
        return FishLedger.transition(c, uid, expected, next);
    }

    static void deliver(
            Connection c,
            UUID recipient,
            int season,
            @Nullable UUID uid,
            String itemId,
            int amount,
            byte[] data,
            String source,
            String ref)
            throws SQLException {
        if (uid != null
                && !move(
                        c,
                        uid,
                        itemId,
                        amount,
                        season,
                        FishLedger.State.IN_AUCTION,
                        FishLedger.State.ACTIVE)) {
            throw new SQLException("Auction item ledger mismatch for " + ref);
        }
        if (!MailManager.insert(c, recipient, season, "item", data, 0, source, ref, false, null)) {
            throw new SQLException("Auction item mail already exists for " + ref);
        }
    }
}
