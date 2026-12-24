package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import wiki.creeper.harbor.common.content.type.Balance;

/**
 * Friend letters have no attachment path. Validate the pair and quota in the insertion transaction.
 */
final class FriendPost {
    private FriendPost() {}

    static int dailyLimit(Balance balance) {
        return Math.max(0, balance.integer("social.mail.daily_limit", 0));
    }

    static void accept(Connection c, UUID who, boolean yes) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO economy_post_preference(uuid,accepts) VALUES (?,?) ON DUPLICATE KEY UPDATE accepts=VALUES(accepts)")) {
            ps.setString(1, who.toString());
            ps.setBoolean(2, yes);
            ps.executeUpdate();
        }
    }

    static Optional<UUID> deliver(
            Connection c,
            UUID sender,
            String name,
            String receiver,
            String body,
            int season,
            LocalDate day,
            int limit)
            throws SQLException {
        if (limit <= 0) return Optional.empty();
        UUID owner;
        try (var ps =
                c.prepareStatement(
                        "SELECT uuid FROM players WHERE name=? ORDER BY last_join DESC LIMIT 1")) {
            ps.setString(1, receiver);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                owner = UUID.fromString(rs.getString(1));
            }
        }
        if (sender.equals(owner)) return Optional.empty();
        String a = sender.toString(), b = owner.toString();
        if (!pair(
                        c,
                        "SELECT 1 FROM social_friend WHERE (a=? AND b=?) OR (a=? AND b=?) FOR UPDATE",
                        a,
                        b)
                || pair(
                        c,
                        "SELECT 1 FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?) FOR UPDATE",
                        a,
                        b)) return Optional.empty();
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO economy_post_preference(uuid) VALUES (?),(?) ON DUPLICATE KEY UPDATE uuid=uuid")) {
            ps.setString(1, a);
            ps.setString(2, b);
            ps.executeUpdate();
        }
        try (var ps =
                c.prepareStatement(
                        "SELECT accepts FROM economy_post_preference WHERE uuid=? FOR UPDATE")) {
            ps.setString(1, b);
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || !rs.getBoolean(1)) return Optional.empty();
            }
        }
        try (var ps =
                c.prepareStatement(
                        "UPDATE economy_post_preference SET sent_count=IF(sent_day=?,sent_count+1,1),sent_day=? WHERE uuid=? AND (sent_day IS NULL OR sent_day<>? OR sent_count<?)")) {
            ps.setObject(1, day);
            ps.setObject(2, day);
            ps.setString(3, a);
            ps.setObject(4, day);
            ps.setInt(5, limit);
            if (ps.executeUpdate() != 1) return Optional.empty();
        }
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO mailbox (uuid,season,kind,source,state,letter_sender,letter_body,ref_id) VALUES (?,?,'letter','friend','LETTER',?,?,?)")) {
            ps.setString(1, b);
            ps.setInt(2, season);
            ps.setString(3, name);
            ps.setString(4, body);
            ps.setString(5, UUID.randomUUID().toString());
            ps.executeUpdate();
        }
        return Optional.of(owner);
    }

    private static boolean pair(Connection c, String query, String a, String b)
            throws SQLException {
        try (var ps = c.prepareStatement(query)) {
            ps.setString(1, a);
            ps.setString(2, b);
            ps.setString(3, b);
            ps.setString(4, a);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
