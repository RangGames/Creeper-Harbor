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

    /** Member roles (social_room_member.role). */
    public static final String MEMBER = "member";

    /** Open chat sub-owner: may rename, edit the intro and send members away. */
    public static final String MANAGER = "manager";

    /** A member of a room, how far they have read and their role. */
    public record Member(UUID uuid, String name, long lastRead, String role) {

        public boolean manager() {
            return MANAGER.equals(role);
        }
    }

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
            int unread,
            boolean pinned) {

        public Room {
            members = List.copyOf(members);
        }

        /** The member with this uuid, if in the room. */
        public @Nullable Member member(UUID uuid) {
            return members.stream().filter(m -> m.uuid().equals(uuid)).findFirst().orElse(null);
        }

        /** Owner of an open chat room, or one of its sub-owners. */
        public boolean staff(UUID uuid) {
            if (uuid.equals(owner)) {
                return true;
            }
            Member m = member(uuid);
            return m != null && m.manager();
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
            @Nullable Instant last,
            int max,
            boolean locked,
            @Nullable String intro) {}

    /** Settings of an open chat room (max 0 = the default). */
    public record OpenSettings(
            @Nullable String password, boolean hidden, int max, @Nullable String intro) {

        /** The member limit, the default when the owner set none. */
        public int max(int fallback) {
            return max <= 0 ? fallback : Math.min(max, fallback);
        }
    }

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

    /**
     * Public open chat rooms with anyone in them, the most recently active first (private rooms are
     * left out: they are joined by number or invitation).
     */
    public CompletableFuture<List<OpenRoom>> openRooms(int limit, int defaultMax) {
        return db.async(
                c -> {
                    List<OpenRoom> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT r.id, r.name, p.name, (SELECT COUNT(*) FROM"
                                            + " social_room_member m WHERE m.room = r.id) AS n,"
                                            + " (SELECT MAX(s.created_at) FROM social_message s WHERE"
                                            + " s.room = r.id) AS last, r.max_members, r.password IS"
                                            + " NOT NULL, r.intro FROM social_room r LEFT JOIN"
                                            + " players p ON p.uuid = r.owner WHERE r.kind = ? AND"
                                            + " NOT r.hidden HAVING n > 0 ORDER BY last IS NULL,"
                                            + " last DESC, r.id DESC LIMIT ?")) {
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
                                                last == null ? null : DbClock.at(c, last),
                                                new OpenSettings(null, false, rs.getInt(6), null)
                                                        .max(defaultMax),
                                                rs.getBoolean(7),
                                                rs.getString(8)));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Settings of an open chat room (empty if it is not one). */
    public CompletableFuture<Optional<OpenSettings>> settings(long room) {
        return db.async(c -> settings(c, room));
    }

    private static Optional<OpenSettings> settings(Connection c, long room) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT password, hidden, max_members, intro FROM social_room WHERE id = ?"
                                + " AND kind = ?")) {
            ps.setLong(1, room);
            ps.setString(2, OPEN);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(
                        new OpenSettings(
                                rs.getString(1), rs.getBoolean(2), rs.getInt(3), rs.getString(4)));
            }
        }
    }

    /** Result of joining an open chat room. */
    public enum JoinResult {
        JOINED,
        ALREADY,
        FULL,
        GONE,
        /** It has a password and none (or a wrong one) was given. */
        PASSWORD,
        WRONG_PASSWORD,
        /** The player was sent away from it. */
        BANNED
    }

    /**
     * Joins an open chat room if it has room for one more.
     *
     * @param password what the player typed, null if not asked yet
     * @param invited true when a member brought them in (no password asked)
     */
    public CompletableFuture<JoinResult> joinOpen(
            long room, UUID uuid, int defaultMax, @Nullable String password, boolean invited) {
        return db.async(
                c -> {
                    Optional<OpenSettings> found = settings(c, room);
                    if (found.isEmpty()) {
                        return JoinResult.GONE;
                    }
                    OpenSettings s = found.get();
                    List<Member> members = members(c, room);
                    if (members.stream().anyMatch(m -> m.uuid().equals(uuid))) {
                        return JoinResult.ALREADY;
                    }
                    if (members.isEmpty()) {
                        return JoinResult.GONE;
                    }
                    if (banned(c, room, uuid)) {
                        return JoinResult.BANNED;
                    }
                    if (members.size() >= s.max(defaultMax)) {
                        return JoinResult.FULL;
                    }
                    if (!invited && s.password() != null) {
                        if (password == null) {
                            return JoinResult.PASSWORD;
                        }
                        if (!s.password().equals(password)) {
                            return JoinResult.WRONG_PASSWORD;
                        }
                    }
                    addMember(c, room, uuid);
                    return JoinResult.JOINED;
                });
    }

    private static boolean banned(Connection c, long room, UUID uuid) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT 1 FROM social_room_ban WHERE room = ? AND uuid = ?")) {
            ps.setLong(1, room);
            ps.setObject(2, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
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

    /** Sets the password (null = none), privacy, member limit (0 = default) and intro. */
    public CompletableFuture<Void> saveSettings(long room, OpenSettings s) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_room SET password = ?, hidden = ?, max_members ="
                                            + " ?, intro = ? WHERE id = ? AND kind = ?")) {
                        ps.setString(1, s.password());
                        ps.setBoolean(2, s.hidden());
                        if (s.max() > 0) {
                            ps.setInt(3, s.max());
                        } else {
                            ps.setNull(3, java.sql.Types.INTEGER);
                        }
                        ps.setString(4, s.intro());
                        ps.setLong(5, room);
                        ps.setString(6, OPEN);
                        ps.executeUpdate();
                    }
                });
    }

    /** Makes a member a sub-owner or a plain member again. */
    public CompletableFuture<Void> role(long room, UUID member, String role) {
        return db.asyncVoid(c -> role(c, room, member, role));
    }

    private static void role(Connection c, long room, UUID member, String role)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE social_room_member SET role = ? WHERE room = ? AND uuid = ?")) {
            ps.setString(1, role);
            ps.setLong(2, room);
            ps.setObject(3, member);
            ps.executeUpdate();
        }
    }

    /** Hands an open chat room to another member (who stops being a sub-owner). */
    public CompletableFuture<Void> transfer(long room, UUID next) {
        return db.asyncVoid(
                c -> {
                    setOwner(c, room, next);
                    role(c, room, next, MEMBER);
                });
    }

    private static void setOwner(Connection c, long room, @Nullable UUID owner)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("UPDATE social_room SET owner = ? WHERE id = ?")) {
            ps.setObject(1, owner);
            ps.setLong(2, room);
            ps.executeUpdate();
        }
    }

    /** Sends a member away from an open chat room; they cannot come back until let in again. */
    public CompletableFuture<Void> kick(long room, UUID member) {
        return db.asyncVoid(
                c -> {
                    removeMember(c, room, member);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO social_room_ban (room, uuid) VALUES (?,"
                                            + " ?)")) {
                        ps.setLong(1, room);
                        ps.setObject(2, member);
                        ps.executeUpdate();
                    }
                });
    }

    /** People sent away from a room. */
    public CompletableFuture<List<Member>> bans(long room) {
        return db.async(
                c -> {
                    List<Member> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT b.uuid, p.name FROM social_room_ban b JOIN players p"
                                            + " ON p.uuid = b.uuid WHERE b.room = ? ORDER BY"
                                            + " b.banned_at DESC")) {
                        ps.setLong(1, room);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Member(
                                                UUID.fromString(rs.getString(1)),
                                                rs.getString(2),
                                                0,
                                                MEMBER));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Lets someone sent away come back. */
    public CompletableFuture<Void> unban(long room, UUID uuid) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "DELETE FROM social_room_ban WHERE room = ? AND uuid = ?")) {
                        ps.setLong(1, room);
                        ps.setObject(2, uuid);
                        ps.executeUpdate();
                    }
                });
    }

    private static void removeMember(Connection c, long room, UUID member) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("DELETE FROM social_room_member WHERE room = ? AND uuid = ?")) {
            ps.setLong(1, room);
            ps.setObject(2, member);
            ps.executeUpdate();
        }
    }

    /** What leaving did to an open chat room. */
    public record Left(@Nullable Member newOwner, boolean closed) {}

    /**
     * Leaves a room. An open chat owner hands the room to the first sub-owner, else to the member
     * who joined first; the last one out closes it (its messages and settings go).
     */
    public CompletableFuture<Left> leaveRoom(long room, UUID member) {
        return db.async(
                c -> {
                    removeMember(c, room, member);
                    String kind;
                    UUID owner;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT kind, owner FROM social_room WHERE id = ?")) {
                        ps.setLong(1, room);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                return new Left(null, true);
                            }
                            kind = rs.getString(1);
                            owner = uuid(rs.getString(2));
                        }
                    }
                    if (!OPEN.equals(kind)) {
                        return new Left(null, false);
                    }
                    List<Member> left = members(c, room);
                    if (left.isEmpty()) {
                        for (String sql :
                                List.of(
                                        "DELETE FROM social_room_ban WHERE room = ?",
                                        "DELETE FROM social_message WHERE room = ?",
                                        "DELETE FROM social_room WHERE id = ?")) {
                            try (PreparedStatement ps = c.prepareStatement(sql)) {
                                ps.setLong(1, room);
                                ps.executeUpdate();
                            }
                        }
                        return new Left(null, true);
                    }
                    if (!member.equals(owner)) {
                        return new Left(null, false);
                    }
                    Member next =
                            left.stream()
                                    .filter(Member::manager)
                                    .findFirst()
                                    .orElse(left.getFirst());
                    setOwner(c, room, next.uuid());
                    role(c, room, next.uuid(), MEMBER);
                    return new Left(next, false);
                });
    }

    /** Pins a room to the top of the player's room list, or unpins it. */
    public CompletableFuture<Void> pin(long room, UUID member, boolean pinned) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_room_member SET pinned = ? WHERE room = ? AND"
                                            + " uuid = ?")) {
                        ps.setBoolean(1, pinned);
                        ps.setLong(2, room);
                        ps.setObject(3, member);
                        ps.executeUpdate();
                    }
                });
    }

    /** How a player's room list is sorted and what the room icons tell (lore bits, -1 = all). */
    public record ListPrefs(String sort, int lore) {}

    public CompletableFuture<ListPrefs> listPrefs(UUID player) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT sort, lore FROM social_talk_pref WHERE uuid = ?")) {
                        ps.setObject(1, player);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next()
                                    ? new ListPrefs(rs.getString(1), rs.getInt(2))
                                    : new ListPrefs("recent", -1);
                        }
                    }
                });
    }

    public CompletableFuture<Void> saveListPrefs(UUID player, ListPrefs prefs) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_talk_pref (uuid, sort, lore) VALUES (?, ?,"
                                            + " ?) ON DUPLICATE KEY UPDATE sort = VALUES(sort), lore"
                                            + " = VALUES(lore)")) {
                        ps.setObject(1, player);
                        ps.setString(2, prefs.sort());
                        ps.setInt(3, prefs.lore());
                        ps.executeUpdate();
                    }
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
                        "SELECT m.uuid, p.name, m.last_read, m.role FROM social_room_member m JOIN"
                                + " players"
                                + " p ON p.uuid = m.uuid WHERE m.room = ? ORDER BY m.joined_at")) {
            ps.setLong(1, room);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new Member(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    rs.getLong(3),
                                    rs.getString(4)));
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
                    return Optional.of(new Room(id, kind, name, owner, members, null, 0, false));
                });
    }

    /** Rooms of a player, newest message first, with the last message and unread count. */
    public CompletableFuture<List<Room>> rooms(UUID self) {
        return db.async(
                c -> {
                    Map<Long, String[]> rooms = new LinkedHashMap<>();
                    Map<Long, Long> lastRead = new HashMap<>();
                    Map<Long, Long> cleared = new HashMap<>();
                    java.util.Set<Long> pinned = new java.util.HashSet<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT r.id, r.kind, r.name, m.last_read, r.owner,"
                                            + " m.cleared, m.pinned FROM"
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
                                if (rs.getBoolean(7)) {
                                    pinned.add(rs.getLong(1));
                                }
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
                                        unread(c, id, self, lastRead.getOrDefault(id, 0L)),
                                        pinned.contains(id)));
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
