package wiki.creeper.harbor.social.profile;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.social.Pair;

/** Profile rows: introduction, best friend, guestbook and the facts snapshot. */
public final class ProfileStore {

    /** A guestbook line. */
    public record Guest(String writer, String body, Instant at) {}

    /** Everything the profile screen shows. */
    public record View(
            UUID uuid,
            String name,
            Instant firstJoin,
            Instant lastJoin,
            long playSeconds,
            String intro,
            int hearts,
            int fans,
            Map<String, Integer> praise,
            int friends,
            @Nullable String bestFriend,
            Map<String, String> facts,
            List<Guest> guestbook) {

        public View {
            praise = Map.copyOf(praise);
            facts = Map.copyOf(facts);
            guestbook = List.copyOf(guestbook);
        }
    }

    private static final int GUESTBOOK_SHOWN = 5;

    private final Database db;

    public ProfileStore(Database db) {
        this.db = db;
    }

    public CompletableFuture<Optional<View>> load(UUID uuid) {
        return db.async(
                c -> {
                    String name;
                    Instant first;
                    Instant last;
                    long play;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT name, first_join, last_join, playtime FROM players"
                                            + " WHERE uuid = ?")) {
                        ps.setObject(1, uuid);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                return Optional.empty();
                            }
                            name = rs.getString(1);
                            first = rs.getTimestamp(2).toInstant();
                            last = rs.getTimestamp(3).toInstant();
                            play = rs.getLong(4);
                        }
                    }
                    String intro = "";
                    int hearts = 0;
                    int fans = 0;
                    String bestFriend = null;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT s.intro, s.hearts, s.fans, p.name FROM social_profile s"
                                            + " LEFT JOIN players p ON p.uuid = s.best_friend WHERE"
                                            + " s.uuid = ?")) {
                        ps.setObject(1, uuid);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                intro = rs.getString(1) == null ? "" : rs.getString(1);
                                hearts = rs.getInt(2);
                                fans = rs.getInt(3);
                                bestFriend = rs.getString(4);
                            }
                        }
                    }
                    Map<String, Integer> praise = new LinkedHashMap<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT kind, count FROM social_praise WHERE uuid = ?")) {
                        ps.setObject(1, uuid);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                praise.put(rs.getString(1), rs.getInt(2));
                            }
                        }
                    }
                    int friends;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM social_friend WHERE a = ? OR b = ?")) {
                        ps.setObject(1, uuid);
                        ps.setObject(2, uuid);
                        try (ResultSet rs = ps.executeQuery()) {
                            friends = rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                    return Optional.of(
                            new View(
                                    uuid,
                                    name,
                                    first,
                                    last,
                                    play,
                                    intro,
                                    hearts,
                                    fans,
                                    praise,
                                    friends,
                                    bestFriend,
                                    facts(c, uuid),
                                    guestbook(c, uuid, 0, GUESTBOOK_SHOWN)));
                });
    }

    private static Map<String, String> facts(Connection c, UUID uuid) throws SQLException {
        Map<String, String> out = new LinkedHashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement("SELECT data FROM social_snapshot WHERE uuid = ?")) {
            ps.setObject(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    try {
                        JsonObject json = JsonParser.parseString(rs.getString(1)).getAsJsonObject();
                        for (Map.Entry<String, JsonElement> e : json.entrySet()) {
                            out.put(e.getKey(), e.getValue().getAsString());
                        }
                    } catch (RuntimeException ignored) {
                        // A broken snapshot shows as empty; the next save replaces it
                    }
                }
            }
        }
        return out;
    }

    private static List<Guest> guestbook(Connection c, UUID owner, int offset, int limit)
            throws SQLException {
        List<Guest> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT p.name, g.body, g.created_at FROM social_guestbook g JOIN players p"
                                + " ON p.uuid = g.writer WHERE g.owner = ? ORDER BY g.id DESC"
                                + " LIMIT ? OFFSET ?")) {
            ps.setObject(1, owner);
            ps.setInt(2, limit);
            ps.setInt(3, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new Guest(
                                    rs.getString(1),
                                    rs.getString(2),
                                    rs.getTimestamp(3).toInstant()));
                }
            }
        }
        return out;
    }

    public CompletableFuture<List<Guest>> guestbook(UUID owner, int offset, int limit) {
        return db.async(c -> guestbook(c, owner, offset, limit));
    }

    /**
     * Adds a guestbook line.
     *
     * @return false if this writer already wrote to this owner today
     */
    public CompletableFuture<Boolean> writeGuestbook(
            UUID owner, UUID writer, String body, LocalDate day) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_guestbook (owner, writer, body, day)"
                                            + " VALUES (?, ?, ?, ?)")) {
                        ps.setObject(1, owner);
                        ps.setObject(2, writer);
                        ps.setString(3, body);
                        ps.setDate(4, Date.valueOf(day));
                        ps.executeUpdate();
                        return true;
                    } catch (SQLIntegrityConstraintViolationException already) {
                        return false;
                    }
                });
    }

    public CompletableFuture<Void> setIntro(UUID uuid, String intro) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_profile (uuid, intro) VALUES (?, ?) ON"
                                            + " DUPLICATE KEY UPDATE intro = VALUES(intro)")) {
                        ps.setObject(1, uuid);
                        ps.setString(2, intro);
                        ps.executeUpdate();
                    }
                });
    }

    /**
     * Sets the best friend (must be a friend) or clears it with null.
     *
     * @return false if they are not friends
     */
    public CompletableFuture<Boolean> setBestFriend(UUID uuid, @Nullable UUID friend) {
        return db.async(
                c -> {
                    if (friend != null) {
                        Pair pair = Pair.of(uuid, friend);
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "SELECT 1 FROM social_friend WHERE a = ? AND b = ?")) {
                            ps.setObject(1, pair.a());
                            ps.setObject(2, pair.b());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) {
                                    return false;
                                }
                            }
                        }
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_profile (uuid, best_friend) VALUES (?, ?)"
                                            + " ON DUPLICATE KEY UPDATE best_friend ="
                                            + " VALUES(best_friend)")) {
                        ps.setObject(1, uuid);
                        ps.setObject(2, friend);
                        ps.executeUpdate();
                    }
                    return true;
                });
    }

    /** Merges these facts into the stored snapshot (keys not given stay as they were). */
    public CompletableFuture<Void> mergeFacts(UUID uuid, Map<String, String> facts) {
        if (facts.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return db.asyncVoid(
                c -> {
                    Map<String, String> all = new LinkedHashMap<>(facts(c, uuid));
                    all.putAll(facts);
                    JsonObject json = new JsonObject();
                    all.forEach(json::addProperty);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_snapshot (uuid, data, updated_at) VALUES"
                                            + " (?, ?, ?) ON DUPLICATE KEY UPDATE data ="
                                            + " VALUES(data), updated_at = VALUES(updated_at)")) {
                        ps.setObject(1, uuid);
                        ps.setString(2, json.toString());
                        ps.setTimestamp(3, Timestamp.from(Instant.now()));
                        ps.executeUpdate();
                    }
                });
    }
}
