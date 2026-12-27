package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Database operations shared by transactional item delivery and timed settlement. */
final class MailRows {
    private MailRows() {}

    // The database and server may have different local time zones. Read instants as epoch millis.
    static final String SELECT =
            "SELECT id, kind, item_data, gold, source, UNIX_TIMESTAMP(created_at) * 1000, state, UNIX_TIMESTAMP(hold_until) * 1000, UNIX_TIMESTAMP(expires_at) * 1000, letter_sender, letter_body FROM mailbox";

    static boolean insert(
            Connection c,
            UUID player,
            int season,
            String kind,
            byte @Nullable [] data,
            long gold,
            String source,
            @Nullable String refId,
            boolean held,
            @Nullable Instant holdUntil)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO mailbox (uuid, season, kind, item_data, gold, source, ref_id, state, hold_until)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, FROM_UNIXTIME(?))")) {
            ps.setString(1, player.toString());
            ps.setInt(2, season);
            ps.setString(3, kind);
            if (data == null) {
                ps.setNull(4, Types.BLOB);
            } else {
                ps.setBytes(4, data);
            }
            ps.setLong(5, gold);
            ps.setString(6, source);
            ps.setString(7, refId);
            ps.setString(8, held ? "HELD" : "UNCLAIMED");
            if (holdUntil == null) {
                ps.setNull(9, Types.DECIMAL);
            } else {
                ps.setBigDecimal(9, java.math.BigDecimal.valueOf(holdUntil.toEpochMilli(), 3));
            }
            // With CLIENT_FOUND_ROWS a no-op upsert also reports one affected row.
            // Only a duplicate reference is idempotent. Never hide other write errors.
            try {
                ps.executeUpdate();
            } catch (SQLException e) {
                if (refId != null && e.getErrorCode() == 1062) {
                    return false;
                }
                throw e;
            }
            MailLog.received(player, kind, data, gold, source, refId, held);
            return true;
        }
    }

    static List<UUID> releaseExpired(Connection c) throws SQLException {
        List<Long> ids = new ArrayList<>();
        List<UUID> owners = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT id, uuid FROM mailbox WHERE state = 'HELD'"
                                + " AND hold_until IS NOT NULL AND hold_until <= CURRENT_TIMESTAMP(3)"
                                + " LIMIT 200 FOR UPDATE")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                    owners.add(UUID.fromString(rs.getString(2)));
                }
            }
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE mailbox SET state = 'UNCLAIMED', hold_until = NULL WHERE id = ? AND state = 'HELD'")) {
            for (long id : ids) {
                ps.setLong(1, id);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        return owners;
    }
}
