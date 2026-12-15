package wiki.creeper.harbor.social.talk;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.Pair;

/** Sora Talk rooms, members and messages (tables social_room*, social_message). */
public final class TalkStore {

    /** Room kinds. */
    public static final String DM = "dm";

    public static final String GROUP = "group";
    public static final String BOTTLE = "bottle";

    /** Open chat: listed for everyone, anyone may join; the owner may rename it. */
    public static final String OPEN = "open";

    /** Whether a room kind is a named room for many (group or open chat). */
    public static boolean named(String kind) {
        return kind.equals(GROUP) || kind.equals(OPEN);
    }

    /** Message kinds. */
    public static final String TEXT = "text";

    public static final String SYSTEM = "system";

    /** A member of a room and how far they have read. */
    public record Member(UUID uuid, String name, long lastRead) {}

    /** A message. {@code sender} null = a notice line. */
    public record Msg(
            long id,
            @Nullable UUID sender,
            String senderName,
            String kind,
            String body,
            Instant at) {}

    /** A room as the room list shows it. */
    public record Room(
            long id,
            String kind,
            @Nullable String name,
            @Nullable UUID owner,
            List<Member> members,
            @Nullable Msg last,
            int unread) {

        public Room {
            members = List.copyOf(members);
        }

        /** Id of the last message (0 if none). */
        public long lastId() {
            Msg m = last;
            return m == null ? 0 : m.id();
        }

        /** The other members. */
        public List<Member> others(UUID self) {
            return members.stream().filter(m -> !m.uuid().equals(self)).toList();
        }
    }

    private final Database db;

    public TalkStore(Database db) {
        this.db = db;
    }

    /** The 1:1 room of two players, made on first use. */
    public CompletableFuture<Long> dm(UUID x, UUID y) {
        return db.async(c -> dm(c, Pair.of(x, y), DM));
    }

    static long dm(Connection c, Pair pair, String kind) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT id FROM social_room WHERE dm_key = ?")) {
            ps.setString(1, pair.dmKey());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long id = rs.getLong(1);
                    addMember(c, id, pair.a());
                    addMember(c, id, pair.b());
                    return id;
                }
            }
        }
        long id = createRoom(c, kind, pair.dmKey(), null);
        addMember(c, id, pair.a());
        addMember(c, id, pair.b());
        return id;
    }

    private static long createRoom(
            Connection c, String kind, @Nullable String dmKey, @Nullable String name)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO social_room (kind, dm_key, name) VALUES (?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, kind);
            ps.setString(2, dmKey);
            ps.setString(3, name);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void addMember(Connection c, long room, UUID uuid) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO social_room_member (room, uuid, last_read) SELECT ?, ?,"
                                + " COALESCE(MAX(id), 0) FROM social_message WHERE room = ?")) {
            ps.setLong(1, room);
            ps.setObject(2, uuid);
            ps.setLong(3, room);
            ps.executeUpdate();
        }
    }

    /** An open chat room as the open chat list shows it. */
    public record OpenRoom(
            long id,
            String name,
            @Nullable String ownerName,
            int members,
            @Nullable Instant last) {}

    /** A new open chat room with its owner as the first member. */
    public CompletableFuture<Long> open(String name, UUID owner) {
        return db.async(
                c -> {
                    long id = createRoom(c, OPEN, null, name);
                    try (PreparedStatement ps =
                            c.prepareStatement("UPDATE social_room SET owner = ? WHERE id = ?")) {
                        ps.setObject(1, owner);
                        ps.setLong(2, id);
                        ps.executeUpdate();
                    }
                    addMember(c, id, owner);
                    return id;
                });
    }

    /** Open chat rooms someone owns. */
    public CompletableFuture<Integer> ownedOpen(UUID owner) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM social_room WHERE kind = ? AND owner ="
                                            + " ?")) {
                        ps.setString(1, OPEN);
                        ps.setObject(2, owner);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                });
    }

    /** Open chat rooms with anyone in them, the most recently active first. */
    public CompletableFuture<List<OpenRoom>> openRooms(int limit) {
        return db.async(
                c -> {
                    List<OpenRoom> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT r.id, r.name, p.name, (SELECT COUNT(*) FROM"
                                            + " social_room_member m WHERE m.room = r.id) AS n,"
                                            + " (SELECT MAX(s.created_at) FROM social_message s WHERE"
                                            + " s.room = r.id) AS last FROM social_room r LEFT JOIN"
                                            + " players p ON p.uuid = r.owner WHERE r.kind = ? HAVING"
                                            + " n > 0 ORDER BY last IS NULL, last DESC, r.id DESC LIMIT"
                                            + " ?")) {
                        ps.setString(1, OPEN);
                        ps.setInt(2, limit);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                java.sql.Timestamp last = rs.getTimestamp(5);
                                String name = rs.getString(2);
                                out.add(
                                        new OpenRoom(
                                                rs.getLong(1),
                                                name == null ? "" : name,
                                                rs.getString(3),
                                                rs.getInt(4),
                                                last == null ? null : DbClock.at(c, last)));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Result of joining an open chat room. */
    public enum JoinResult {
        JOINED,
        ALREADY,
        FULL,
        GONE
    }

    /** Joins an open chat room if it has room for one more. */
    public CompletableFuture<JoinResult> joinOpen(long room, UUID uuid, int max) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement("SELECT kind FROM social_room WHERE id = ?")) {
                        ps.setLong(1, room);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next() || !OPEN.equals(rs.getString(1))) {
                                return JoinResult.GONE;
                            }
                        }
                    }
                    List<Member> members = members(c, room);
                    if (members.stream().anyMatch(m -> m.uuid().equals(uuid))) {
                        return JoinResult.ALREADY;
                    }
                    if (members.isEmpty()) {
                        return JoinResult.GONE;
                    }
                    if (members.size() >= max) {
                        return JoinResult.FULL;
                    }
                    addMember(c, room, uuid);
                    return JoinResult.JOINED;
                });
    }

    /** Renames a group or open chat room. */
    public CompletableFuture<Void> rename(long room, String name) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement("UPDATE social_room SET name = ? WHERE id = ?")) {
                        ps.setString(1, name);
                        ps.setLong(2, room);
                        ps.executeUpdate();
                    }
                });
    }

    /**
     * Leaves a room; an open chat owner hands the room to the member who joined first.
     *
     * @return the new owner, if the room changed hands
     */
    public CompletableFuture<Optional<Member>> leaveRoom(long room, UUID member) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "DELETE FROM social_room_member WHERE room = ? AND uuid = ?")) {
                        ps.setLong(1, room);
                        ps.setObject(2, member);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT 1 FROM social_room WHERE id = ? AND kind = ? AND"
                                            + " owner = ?")) {
                        ps.setLong(1, room);
                        ps.setString(2, OPEN);
                        ps.setObject(3, member);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                return Optional.empty();
                            }
                        }
                    }
                    List<Member> left = members(c, room);
                    Member next = left.isEmpty() ? null : left.getFirst();
                    try (PreparedStatement ps =
                            c.prepareStatement("UPDATE social_room SET owner = ? WHERE id = ?")) {
                        ps.setObject(1, next == null ? null : next.uuid());
                        ps.setLong(2, room);
                        ps.executeUpdate();
                    }
                    return Optional.ofNullable(next);
                });
    }

    /**
     * Clears a room's history for one member only (the others keep it): messages up to now are
     * hidden from them and read.
     */
    public CompletableFuture<Void> clear(long room, UUID member) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_room_member m SET m.cleared = (SELECT"
                                            + " COALESCE(MAX(s.id), 0) FROM social_message s WHERE"
                                            + " s.room = ?), m.last_read = GREATEST(m.last_read,"
                                            + " (SELECT COALESCE(MAX(s.id), 0) FROM social_message s"
                                            + " WHERE s.room = ?)) WHERE m.room = ? AND m.uuid ="
                                            + " ?")) {
                        ps.setLong(1, room);
                        ps.setLong(2, room);
                        ps.setLong(3, room);
                        ps.setObject(4, member);
                        ps.executeUpdate();
                    }
                });
    }

    /** A new group room with these members. */
    public CompletableFuture<Long> group(String name, List<UUID> members) {
        return db.async(
                c -> {
                    long id = createRoom(c, GROUP, null, name);
                    for (UUID m : members) {
                        addMember(c, id, m);
                    }
                    return id;
                });
    }

    public CompletableFuture<Void> invite(long room, UUID member) {
        return db.asyncVoid(c -> addMember(c, room, member));
    }

    public CompletableFuture<List<Member>> members(long room) {
        return db.async(c -> members(c, room));
    }

    private static List<Member> members(Connection c, long room) throws SQLException {
        List<Member> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT m.uuid, p.name, m.last_read FROM social_room_member m JOIN players"
                                + " p ON p.uuid = m.uuid WHERE m.room = ? ORDER BY m.joined_at")) {
            ps.setLong(1, room);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new Member(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    rs.getLong(3)));
                }
            }
        }
        return out;
    }

    /** One room with its members, if {@code self} is in it. */
    public CompletableFuture<Optional<Room>> room(long id, UUID self) {
        return db.async(
                c -> {
                    String kind;
                    String name;
                    UUID owner;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT kind, name, owner FROM social_room WHERE id = ?")) {
                        ps.setLong(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                return Optional.empty();
                            }
                            kind = rs.getString(1);
                            name = rs.getString(2);
                            owner = uuid(rs.getString(3));
                        }
                    }
                    List<Member> members = members(c, id);
                    if (members.stream().noneMatch(m -> m.uuid().equals(self))) {
                        return Optional.empty();
                    }
                    return Optional.of(new Room(id, kind, name, owner, members, null, 0));
                });
    }

    /** Rooms of a player, newest message first, with the last message and unread count. */
    public CompletableFuture<List<Room>> rooms(UUID self) {
        return db.async(
                c -> {
                    Map<Long, String[]> rooms = new LinkedHashMap<>();
                    Map<Long, Long> lastRead = new HashMap<>();
                    Map<Long, Long> cleared = new HashMap<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT r.id, r.kind, r.name, m.last_read, r.owner,"
                                            + " m.cleared FROM"
                                            + " social_room_member m JOIN social_room r ON r.id ="
                                            + " m.room WHERE m.uuid = ?")) {
                        ps.setObject(1, self);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                rooms.put(
                                        rs.getLong(1),
                                        new String[] {
                                            rs.getString(2), rs.getString(3), rs.getString(5)
                                        });
                                lastRead.put(rs.getLong(1), rs.getLong(4));
                                cleared.put(rs.getLong(1), rs.getLong(6));
                            }
                        }
                    }
                    List<Room> out = new ArrayList<>();
                    for (Map.Entry<Long, String[]> e : rooms.entrySet()) {
                        long id = e.getKey();
                        long hidden = cleared.getOrDefault(id, 0L);
                        List<Msg> last = messages(c, id, hidden, Long.MAX_VALUE, 1);
                        if (last.isEmpty() && hidden > 0 && !named(e.getValue()[0])) {
                            // a 1:1 room whose history the player cleared: back on a new message
                            continue;
                        }
                        out.add(
                                new Room(
                                        id,
                                        e.getValue()[0],
                                        e.getValue()[1],
                                        uuid(e.getValue()[2]),
                                        members(c, id),
                                        last.isEmpty() ? null : last.getFirst(),
                                        unread(c, id, self, lastRead.getOrDefault(id, 0L))));
                    }
                    out.sort((x, y) -> Long.compare(y.lastId(), x.lastId()));
                    return out;
                });
    }

    private static @Nullable UUID uuid(@Nullable String raw) {
        return raw == null ? null : UUID.fromString(raw);
    }

    private static int unread(Connection c, long room, UUID self, long lastRead)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT COUNT(*) FROM social_message WHERE room = ? AND id > ? AND (sender"
                                + " IS NULL OR sender <> ?)")) {
            ps.setLong(1, room);
            ps.setLong(2, lastRead);
            ps.setObject(3, self);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Unread messages over all rooms of a player. */
    public CompletableFuture<Integer> unreadTotal(UUID self) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM social_room_member m JOIN social_message"
                                            + " s ON s.room = m.room AND s.id > m.last_read WHERE"
                                            + " m.uuid = ? AND (s.sender IS NULL OR s.sender <>"
                                            + " ?)")) {
                        ps.setObject(1, self);
                        ps.setObject(2, self);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                });
    }

    /**
     * Messages {@code viewer} sees before {@code beforeId} (not those they cleared), oldest first,
     * at most {@code limit}.
     */
    public CompletableFuture<List<Msg>> messages(long room, UUID viewer, long beforeId, int limit) {
        return db.async(c -> messages(c, room, cleared(c, room, viewer), beforeId, limit));
    }

    private static long cleared(Connection c, long room, UUID viewer) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT cleared FROM social_room_member WHERE room = ? AND uuid = ?")) {
            ps.setLong(1, room);
            ps.setObject(2, viewer);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Messages after {@code afterId} and before {@code beforeId}, oldest first. */
    private static List<Msg> messages(
            Connection c, long room, long afterId, long beforeId, int limit) throws SQLException {
        List<Msg> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT s.id, s.sender, p.name, s.kind, s.body, s.created_at FROM"
                                + " social_message s LEFT JOIN players p ON p.uuid = s.sender"
                                + " WHERE s.room = ? AND s.id > ? AND s.id < ? ORDER BY s.id DESC"
                                + " LIMIT ?")) {
            ps.setLong(1, room);
            ps.setLong(2, afterId);
            ps.setLong(3, beforeId);
            ps.setInt(4, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String sender = rs.getString(2);
                    String name = rs.getString(3);
                    out.add(
                            new Msg(
                                    rs.getLong(1),
                                    sender == null ? null : UUID.fromString(sender),
                                    name == null ? "" : name,
                                    rs.getString(4),
                                    rs.getString(5),
                                    DbClock.at(c, rs.getTimestamp(6))));
                }
            }
        }
        Collections.reverse(out);
        return out;
    }

    /**
     * Stores a message; the sender has read up to it.
     *
     * @param sender null for a notice line
     * @return the stored message
     */
    public CompletableFuture<Msg> post(
            long room, @Nullable PlayerRef sender, String kind, String body) {
        return db.async(
                c -> {
                    long id;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_message (room, sender, kind, body) VALUES"
                                            + " (?, ?, ?, ?)",
                                    Statement.RETURN_GENERATED_KEYS)) {
                        ps.setLong(1, room);
                        ps.setObject(2, sender == null ? null : sender.uuid());
                        ps.setString(3, kind);
                        ps.setString(4, body);
                        ps.executeUpdate();
                        try (ResultSet rs = ps.getGeneratedKeys()) {
                            rs.next();
                            id = rs.getLong(1);
                        }
                    }
                    if (sender != null) {
                        markRead(c, room, sender.uuid(), id);
                    }
                    return new Msg(
                            id,
                            sender == null ? null : sender.uuid(),
                            sender == null ? "" : sender.name(),
                            kind,
                            body,
                            Instant.now());
                });
    }

    private static void markRead(Connection c, long room, UUID uuid, long upTo)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE social_room_member SET last_read = GREATEST(last_read, ?) WHERE"
                                + " room = ? AND uuid = ?")) {
            ps.setLong(1, upTo);
            ps.setLong(2, room);
            ps.setObject(3, uuid);
            ps.executeUpdate();
        }
    }

    public CompletableFuture<Void> markRead(long room, UUID uuid, long upTo) {
        return db.asyncVoid(c -> markRead(c, room, uuid, upTo));
    }
}
