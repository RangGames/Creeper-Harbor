package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/**
 * An item is reserved before touching the live inventory. Only a save of the inventory containing
 * that delivery may acknowledge it. A session that never saved leaves the original mail
 * recoverable.
 */
record ItemClaim(UUID owner, long id, UUID token) {
    ItemClaim(UUID owner, long id) {
        this(owner, id, UUID.randomUUID());
    }

    boolean reserve(Connection connection, byte[] expected) throws SQLException {
        try (var ps =
                connection.prepareStatement(
                        "UPDATE mailbox SET state='CLAIMING', claim_token=?"
                                + " WHERE id=? AND uuid=? AND kind='item' AND state='UNCLAIMED'"
                                + " AND item_data=?"
                                + LetterStore.LIVE)) {
            ps.setString(1, token.toString());
            ps.setLong(2, id);
            ps.setString(3, owner.toString());
            ps.setBytes(4, expected);
            return ps.executeUpdate() == 1;
        }
    }

    /** Runs inside the player_inventory write, including a superseding quit or handoff save. */
    void acknowledge(Connection connection) throws SQLException {
        if (finish(connection, "state='CLAIMED', claimed_at=CURRENT_TIMESTAMP(3)")) return;
        if (!acknowledged(connection)) throw new SQLException("우편 수령 예약이 바뀌어 저장할 수 없습니다: " + id);
    }

    boolean acknowledged(Connection connection) throws SQLException {
        // A later snapshot may have been captured before the previous save completed.
        try (var ps =
                connection.prepareStatement(
                        "SELECT 1 FROM mailbox WHERE id=? AND uuid=? AND claim_token=? AND state='CLAIMED' FOR UPDATE")) {
            bind(ps);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    boolean release(Connection connection) throws SQLException {
        return finish(connection, "state='UNCLAIMED', claim_token=NULL");
    }

    private boolean finish(Connection connection, String change) throws SQLException {
        try (var ps =
                connection.prepareStatement(
                        "UPDATE mailbox SET "
                                + change
                                + " WHERE id=? AND uuid=? AND claim_token=? AND state='CLAIMING'")) {
            bind(ps);
            return ps.executeUpdate() == 1;
        }
    }

    private void bind(java.sql.PreparedStatement ps) throws SQLException {
        ps.setLong(1, id);
        ps.setString(2, owner.toString());
        ps.setString(3, token.toString());
    }

    /** Only called after the new session has acquired the lock, before its first item claim. */
    static int recover(Connection connection, UUID owner) throws SQLException {
        try (var ps =
                connection.prepareStatement(
                        "UPDATE mailbox SET state='UNCLAIMED', claim_token=NULL"
                                + " WHERE uuid=? AND state='CLAIMING' AND kind='item'")) {
            ps.setString(1, owner.toString());
            return ps.executeUpdate();
        }
    }
}
