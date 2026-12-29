package wiki.creeper.harbor.social.friend;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.Pair;

/** Friendships, requests, blocks and friend codes (tables social_friend*, social_block). */
public final class FriendStore {

    /** A friend of someone. */
    public record Friend(UUID uuid, String name, Instant since, int points) {}

    /** A menu action refers to the specific relationship the player saw. */
    public record Entry(PlayerRef player, Instant createdAt) {}

    /** What a friend request turned into. */
    public enum RequestResult {
        SENT,
        /** The other side had already asked: now friends. */
        BECAME_FRIENDS,
        ALREADY_FRIENDS,
        ALREADY_SENT,
        BLOCKED,
        SELF_FULL,
        TARGET_FULL,
        SELF
    }

    /** What accepting a request turned into. */
    public enum AcceptResult {
        OK,
        NO_REQUEST,
        SELF_FULL,
        TARGET_FULL
    }

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;

    private final Database db;
    private final SecureRandom random = new SecureRandom();

    public FriendStore(Database db) {
        this.db = db;
    }

    public CompletableFuture<List<Friend>> friends(UUID player) {
        return db.async(
                c -> {
                    List<Friend> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT IF(f.a = ?, f.b, f.a) AS other, p.name, f.since,"
                                            + " f.points FROM social_friend f JOIN players p ON"
                                            + " p.uuid = IF(f.a = ?, f.b, f.a) WHERE f.a = ? OR f.b"
                                            + " = ? ORDER BY f.points DESC, p.name")) {
                        for (int i = 1; i <= 4; i++) {
                            ps.setObject(i, player);
                        }
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Friend(
                                                UUID.fromString(rs.getString(1)),
                                                rs.getString(2),
                                                rs.getTimestamp(3).toInstant(),
                                                rs.getInt(4)));
                            }
                        }
                    }
                    return out;
                });
    }

    /** UUIDs only (the online cache). */
    public CompletableFuture<Set<UUID>> friendIds(UUID player) {
        return db.async(c -> friendIds(c, player));
    }

    private static Set<UUID> friendIds(Connection c, UUID player) throws SQLException {
        Set<UUID> out = new HashSet<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT IF(a = ?, b, a) FROM social_friend WHERE a = ? OR b = ?")) {
            ps.setObject(1, player);
            ps.setObject(2, player);
            ps.setObject(3, player);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(UUID.fromString(rs.getString(1)));
                }
            }
        }
        return out;
    }

    private static int friendCount(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT COUNT(*) FROM social_friend WHERE a = ? OR b = ?")) {
            ps.setObject(1, player);
            ps.setObject(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // Serialize all requests, accepts and blocks touching either player's friend limit.
    private static void lockPlayers(Connection c, Pair pair) throws SQLException {
        try (var ps = c.prepareStatement("SELECT uuid FROM players WHERE uuid=? FOR UPDATE")) {
            for (UUID id : List.of(pair.a(), pair.b())) {
                ps.setObject(1, id);
                try (var row = ps.executeQuery()) {
                    if (!row.next()) throw new SQLException("Unknown friend account");
                }
            }
        }
    }

    private static boolean areFriends(Connection c, Pair pair) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT 1 FROM social_friend WHERE a = ? AND b = ?")) {
            ps.setObject(1, pair.a());
            ps.setObject(2, pair.b());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Whether either side blocked the other. */
    static boolean blockedEither(Connection c, UUID x, UUID y) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT 1 FROM social_block WHERE (owner = ? AND target = ?) OR (owner = ?"
                                + " AND target = ?)")) {
            ps.setObject(1, x);
            ps.setObject(2, y);
            ps.setObject(3, y);
            ps.setObject(4, x);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public CompletableFuture<Boolean> blockedEither(UUID x, UUID y) {
        return db.async(c -> blockedEither(c, x, y));
    }

    public CompletableFuture<RequestResult> request(UUID sender, UUID target, int max) {
        if (sender.equals(target)) {
            return CompletableFuture.completedFuture(RequestResult.SELF);
        }
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(sender, target));
                    Pair pair = Pair.of(sender, target);
                    if (areFriends(c, pair)) {
                        return RequestResult.ALREADY_FRIENDS;
                    }
                    if (blockedEither(c, sender, target)) {
                        return RequestResult.BLOCKED;
                    }
                    if (friendCount(c, sender) >= max) {
                        return RequestResult.SELF_FULL;
                    }
                    if (hasRequest(c, /* sender= */ target, /* target= */ sender, null)) {
                        if (friendCount(c, target) >= max) {
                            return RequestResult.TARGET_FULL;
                        }
                        link(c, pair);
                        return RequestResult.BECAME_FRIENDS;
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO social_friend_request (sender, target)"
                                            + " VALUES (?, ?)")) {
                        ps.setObject(1, sender);
                        ps.setObject(2, target);
                        return ps.executeUpdate() == 0
                                ? RequestResult.ALREADY_SENT
                                : RequestResult.SENT;
                    }
                });
    }

    private static boolean hasRequest(
            Connection c, UUID sender, UUID target, @Nullable Instant expected)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT created_at FROM social_friend_request WHERE sender = ? AND target = ?")) {
            ps.setObject(1, sender);
            ps.setObject(2, target);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        && (expected == null || expected.equals(rs.getTimestamp(1).toInstant()));
            }
        }
    }

    /** Makes the pair friends and drops their requests both ways. */
    private static void link(Connection c, Pair pair) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO social_friend (a, b, points) VALUES (?, ?, COALESCE((SELECT points FROM social_bond WHERE a=? AND b=?),0))")) {
            ps.setObject(1, pair.a());
            ps.setObject(2, pair.b());
            ps.setObject(3, pair.a());
            ps.setObject(4, pair.b());
            ps.executeUpdate();
        }
        dropRequests(c, pair);
    }

    private static void dropRequests(Connection c, Pair pair) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "DELETE FROM social_friend_request WHERE (sender = ? AND target = ?) OR"
                                + " (sender = ? AND target = ?)")) {
            ps.setObject(1, pair.a());
            ps.setObject(2, pair.b());
            ps.setObject(3, pair.b());
            ps.setObject(4, pair.a());
            ps.executeUpdate();
        }
    }

    public CompletableFuture<AcceptResult> accept(UUID self, UUID sender, int max) {
        return accept(self, sender, max, null);
    }

    CompletableFuture<AcceptResult> accept(
            UUID self, UUID sender, int max, @Nullable Instant expected) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(self, sender));
                    if (!hasRequest(c, sender, self, expected) || blockedEither(c, self, sender)) {
                        return AcceptResult.NO_REQUEST;
                    }
                    if (friendCount(c, self) >= max) {
                        return AcceptResult.SELF_FULL;
                    }
                    if (friendCount(c, sender) >= max) {
                        return AcceptResult.TARGET_FULL;
                    }
                    link(c, Pair.of(self, sender));
                    return AcceptResult.OK;
                });
    }

    /**
     * Makes two players friends at once (the handshake), unless blocked or full.
     *
     * @return the same results as a request that was answered
     */
    public CompletableFuture<RequestResult> handshake(UUID x, UUID y, int max) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(x, y));
                    Pair pair = Pair.of(x, y);
                    if (areFriends(c, pair)) {
                        return RequestResult.ALREADY_FRIENDS;
                    }
                    if (blockedEither(c, x, y)) {
                        return RequestResult.BLOCKED;
                    }
                    if (friendCount(c, x) >= max) {
                        return RequestResult.SELF_FULL;
                    }
                    if (friendCount(c, y) >= max) {
                        return RequestResult.TARGET_FULL;
                    }
                    link(c, pair);
                    return RequestResult.BECAME_FRIENDS;
                });
    }

    public CompletableFuture<Boolean> deny(UUID self, UUID sender) {
        return deny(self, sender, null);
    }

    CompletableFuture<Boolean> deny(UUID self, UUID sender, @Nullable Instant expected) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(self, sender));
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "DELETE FROM social_friend_request WHERE sender = ? AND"
                                            + " target = ?"
                                            + (expected == null ? "" : " AND created_at = ?"))) {
                        ps.setObject(1, sender);
                        ps.setObject(2, self);
                        if (expected != null) ps.setTimestamp(3, Timestamp.from(expected));
                        return ps.executeUpdate() > 0;
                    }
                });
    }

    /** Requests waiting for {@code self}, oldest first. */
    public CompletableFuture<List<Entry>> incoming(UUID self) {
        return db.async(
                c -> {
                    List<Entry> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT r.sender, p.name, r.created_at FROM social_friend_request r JOIN"
                                            + " players p ON p.uuid = r.sender WHERE r.target = ?"
                                            + " ORDER BY r.created_at, p.name")) {
                        ps.setObject(1, self);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Entry(
                                                new PlayerRef(
                                                        UUID.fromString(rs.getString(1)),
                                                        rs.getString(2)),
                                                rs.getTimestamp(3).toInstant()));
                            }
                        }
                    }
                    return out;
                });
    }

    public CompletableFuture<Boolean> remove(UUID self, UUID other) {
        return remove(self, other, null);
    }

    CompletableFuture<Boolean> remove(UUID self, UUID other, @Nullable Instant expected) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(self, other));
                    Pair pair = Pair.of(self, other);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "DELETE FROM social_friend WHERE a = ? AND b = ?"
                                            + (expected == null ? "" : " AND since = ?"))) {
                        ps.setObject(1, pair.a());
                        ps.setObject(2, pair.b());
                        if (expected != null) ps.setTimestamp(3, Timestamp.from(expected));
                        boolean removed = ps.executeUpdate() > 0;
                        if (!removed) return false;
                        clearBestFriend(c, self, other);
                        clearBestFriend(c, other, self);
                        return true;
                    }
                });
    }

    private static void clearBestFriend(Connection c, UUID owner, UUID friend) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE social_profile SET best_friend = NULL WHERE uuid = ? AND"
                                + " best_friend = ?")) {
            ps.setObject(1, owner);
            ps.setObject(2, friend);
            ps.executeUpdate();
        }
    }

    /**
     * Blocks: also ends the friendship and drops requests both ways.
     *
     * @return whether they were friends
     */
    public CompletableFuture<Boolean> block(UUID self, UUID target) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(self, target));
                    Pair pair = Pair.of(self, target);
                    boolean wereFriends = areFriends(c, pair);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO social_block (owner, target) VALUES (?,"
                                            + " ?)")) {
                        ps.setObject(1, self);
                        ps.setObject(2, target);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement("DELETE FROM social_friend WHERE a = ? AND b = ?")) {
                        ps.setObject(1, pair.a());
                        ps.setObject(2, pair.b());
                        ps.executeUpdate();
                    }
                    dropRequests(c, pair);
                    clearBestFriend(c, self, target);
                    clearBestFriend(c, target, self);
                    return wereFriends;
                });
    }

    public CompletableFuture<Boolean> unblock(UUID self, UUID target) {
        return unblock(self, target, null);
    }

    CompletableFuture<Boolean> unblock(UUID self, UUID target, @Nullable Instant expected) {
        return db.async(
                c -> {
                    lockPlayers(c, Pair.of(self, target));
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "DELETE FROM social_block WHERE owner = ? AND target = ?"
                                            + (expected == null ? "" : " AND created_at = ?"))) {
                        ps.setObject(1, self);
                        ps.setObject(2, target);
                        if (expected != null) ps.setTimestamp(3, Timestamp.from(expected));
                        return ps.executeUpdate() > 0;
                    }
                });
    }

    public CompletableFuture<List<Entry>> blocked(UUID self) {
        return db.async(
                c -> {
                    List<Entry> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT b.target, p.name, b.created_at FROM social_block b JOIN players p"
                                            + " ON p.uuid = b.target WHERE b.owner = ? ORDER BY"
                                            + " p.name")) {
                        ps.setObject(1, self);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Entry(
                                                new PlayerRef(
                                                        UUID.fromString(rs.getString(1)),
                                                        rs.getString(2)),
                                                rs.getTimestamp(3).toInstant()));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Adds friendship points (no-op if not friends). */
    public CompletableFuture<Void> addPoints(UUID x, UUID y, int points) {
        return db.asyncVoid(
                c -> {
                    Pair pair = Pair.of(x, y);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_friend SET points = points + ? WHERE a = ? AND"
                                            + " b = ?")) {
                        ps.setInt(1, points);
                        ps.setObject(2, pair.a());
                        ps.setObject(3, pair.b());
                        ps.executeUpdate();
                    }
                });
    }

    /** This player's friend code, made on first use. */
    public CompletableFuture<String> code(UUID self) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement("SELECT code FROM social_profile WHERE uuid = ?")) {
                        ps.setObject(1, self);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next() && rs.getString(1) != null) {
                                return rs.getString(1);
                            }
                        }
                    }
                    for (int attempt = 0; ; attempt++) {
                        String code = newCode();
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "INSERT INTO social_profile (uuid, code) VALUES (?, ?) ON"
                                                + " DUPLICATE KEY UPDATE code = VALUES(code)")) {
                            ps.setObject(1, self);
                            ps.setString(2, code);
                            ps.executeUpdate();
                            return code;
                        } catch (SQLIntegrityConstraintViolationException taken) {
                            if (attempt >= 5) {
                                throw taken;
                            }
                        }
                    }
                });
    }

    private String newCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }

    public CompletableFuture<Optional<PlayerRef>> byCode(String code) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT s.uuid, p.name FROM social_profile s JOIN players p ON"
                                            + " p.uuid = s.uuid WHERE s.code = ?")) {
                        ps.setString(1, code.toUpperCase(java.util.Locale.ROOT));
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next()
                                    ? Optional.of(
                                            new PlayerRef(
                                                    UUID.fromString(rs.getString(1)),
                                                    rs.getString(2)))
                                    : Optional.empty();
                        }
                    }
                });
    }
}
