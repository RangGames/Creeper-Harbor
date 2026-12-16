package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class LetterStore {
    private LetterStore() {}

    static final String LIVE = " AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP(3))";
    static final String CLAIM =
            "UPDATE mailbox SET state = 'CLAIMED', claimed_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND uuid = ? AND state = 'UNCLAIMED'"
                    + LIVE;

    static void deliver(
            Connection c,
            UUID owner,
            int season,
            String kind,
            byte @Nullable [] data,
            long gold,
            String sender,
            String body,
            int days)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO mailbox (uuid,season,kind,item_data,gold,source,state,letter_sender,letter_body,expires_at) VALUES (?,?,?,?,?,'admin',?,?,?,IF(?=0,NULL,TIMESTAMPADD(DAY,?,CURRENT_TIMESTAMP(3))))")) {
            ps.setString(1, owner.toString());
            ps.setInt(2, season);
            ps.setString(3, kind);
            ps.setBytes(4, data);
            ps.setLong(5, gold);
            ps.setString(6, kind.equals("letter") ? "LETTER" : "UNCLAIMED");
            ps.setString(7, sender);
            ps.setString(8, body);
            ps.setInt(9, days);
            ps.setInt(10, days);
            ps.executeUpdate();
        }
    }

    static int markRead(Connection c, UUID owner, long id) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "UPDATE mailbox SET read_at=CURRENT_TIMESTAMP(3) WHERE uuid=? AND read_at IS NULL AND letter_body IS NOT NULL"
                                + (id == 0 ? "" : " AND id=?"))) {
            ps.setString(1, owner.toString());
            if (id != 0) ps.setLong(2, id);
            return ps.executeUpdate();
        }
    }
}
