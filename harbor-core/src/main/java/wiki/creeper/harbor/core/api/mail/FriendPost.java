package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.PlayerRef;

/**
 * Friend letters have no attachment path. Validate the pair and quota in the insertion transaction.
 */
final class FriendPost {
    private FriendPost() {}

    static int dailyLimit(Balance balance) {
        return Math.max(0, balance.integer("social.mail.daily_limit", 0));
    }

    static int maxLength(Balance balance) {
        return Math.min(500, balance.integer("social.bottle.max_length", 200));
    }

    static boolean valid(String body, int length) {
        return LetterText.valid(body)
                && body.codePointCount(0, body.length()) <= length
                && body.indexOf('§') < 0;
    }

    /** A read-only snapshot. Delivery still checks the live pair, blocks, preference and quota. */
    record Contacts(List<PlayerRef> friends, boolean accepts, int sentToday) {
        int remaining(int limit) {
            return Math.max(0, limit - sentToday);
        }

        Optional<PlayerRef> named(String name) {
            return friends.stream()
                    .filter(friend -> friend.name().equalsIgnoreCase(name))
                    .findFirst();
        }
    }

    static Contacts contacts(Connection c, UUID owner, LocalDate day) throws SQLException {
        boolean accepts = true;
        int sent = 0;
        try (var ps =
                c.prepareStatement(
                        "SELECT accepts,IF(sent_day=?,sent_count,0) FROM economy_post_preference WHERE uuid=?")) {
            ps.setObject(1, day);
            ps.setString(2, owner.toString());
            try (var rs = ps.executeQuery()) {
                if (rs.next()) {
                    accepts = rs.getBoolean(1);
                    sent = rs.getInt(2);
                }
            }
        }
        var friends = new ArrayList<PlayerRef>();
        try (var ps =
                c.prepareStatement(
                        "SELECT p.uuid,p.name FROM social_friend f JOIN players p ON p.uuid=IF(f.a=?,f.b,f.a)"
                                + " WHERE (f.a=? OR f.b=?) AND NOT EXISTS (SELECT 1 FROM social_block b"
                                + " WHERE (b.owner=f.a AND b.target=f.b) OR (b.owner=f.b AND b.target=f.a))"
                                + " ORDER BY p.name,p.last_join DESC,p.uuid")) {
            for (int i = 1; i <= 3; i++) ps.setString(i, owner.toString());
            try (var rs = ps.executeQuery()) {
                while (rs.next())
                    friends.add(new PlayerRef(UUID.fromString(rs.getString(1)), rs.getString(2)));
            }
        }
        return new Contacts(List.copyOf(friends), accepts, sent);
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
        return deliver(c, sender, name, receiver, body, season, day, limit, null);
    }

    static Optional<UUID> deliver(
            Connection c,
            UUID sender,
            String name,
            String receiver,
            String body,
            int season,
            LocalDate day,
            int limit,
            @Nullable UUID expected)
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
        if (sender.equals(owner) || (expected != null && !expected.equals(owner)))
            return Optional.empty();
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
