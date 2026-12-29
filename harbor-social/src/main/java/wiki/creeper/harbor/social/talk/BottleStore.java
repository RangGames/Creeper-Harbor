package wiki.creeper.harbor.social.talk;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.common.chat.ChatChannel;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.core.api.PlayerLogService;
import wiki.creeper.harbor.social.Pair;

/**
 * Bottle letters (table social_bottle): thrown to the sea once a day, handed to a stranger (one a
 * day each), answered into a bottle room or dropped.
 */
public final class BottleStore {

    private final Database db;

    private final PlayerLogService audit;

    public BottleStore(Database db, PlayerLogService audit) {
        this.db = db;
        this.audit = audit;
    }

    /** A bottle letter. */
    public record Bottle(long id, UUID sender, String body, Instant at) {}

    /**
     * Throws a bottle (once a day).
     *
     * @return the bottle id, or 0 if this player already threw one today
     */
    public CompletableFuture<Long> throwBottle(UUID sender, String body, java.time.LocalDate day) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO social_give (giver, kind, day) VALUES (?,"
                                            + " 'bottle', ?)")) {
                        ps.setObject(1, sender);
                        ps.setDate(2, java.sql.Date.valueOf(day));
                        if (ps.executeUpdate() == 0) {
                            return 0L;
                        }
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_bottle (sender, body) VALUES (?, ?)",
                                    Statement.RETURN_GENERATED_KEYS)) {
                        ps.setObject(1, sender);
                        ps.setString(2, body);
                        ps.executeUpdate();
                        try (ResultSet rs = ps.getGeneratedKeys()) {
                            rs.next();
                            long id = rs.getLong(1);
                            audit.chatInTx(c, sender, ChatChannel.BOTTLE, "bottle=" + id, body);
                            return id;
                        }
                    }
                });
    }

    record Status(boolean received, boolean sent) {}

    /** Read both flags together without loading private messages for the room list. */
    CompletableFuture<Status> status(UUID player, java.time.LocalDate day) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT EXISTS(SELECT 1 FROM social_bottle WHERE receiver = ? AND state = 'held'),"
                                            + " EXISTS(SELECT 1 FROM social_give WHERE giver = ? AND kind = 'bottle' AND day = ?)")) {
                        ps.setObject(1, player);
                        ps.setObject(2, player);
                        ps.setDate(3, java.sql.Date.valueOf(day));
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            return new Status(rs.getBoolean(1), rs.getBoolean(2));
                        }
                    }
                });
    }

    /**
     * Hands a floating bottle to this player (the oldest one not from them, nor from someone either
     * side blocked, nor from a friend). At most one a day per receiver.
     *
     * @param id a specific bottle, or 0 for the oldest that fits
     * @param friends the receiver's friends (they are not strangers)
     */
    public CompletableFuture<Optional<Bottle>> claimBottle(
            long id, UUID receiver, java.time.LocalDate day, java.util.Set<UUID> friends) {
        return db.async(
                c -> {
                    List<Bottle> candidates = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT b.id, b.sender, b.body, b.created_at FROM"
                                            + " social_bottle b WHERE b.state = 'sea' AND b.sender <>"
                                            + " ? AND (? = 0 OR b.id = ?) AND NOT EXISTS (SELECT 1"
                                            + " FROM social_block k WHERE (k.owner = b.sender AND"
                                            + " k.target = ?) OR (k.owner = ? AND k.target ="
                                            + " b.sender)) ORDER BY b.id LIMIT 20")) {
                        ps.setObject(1, receiver);
                        ps.setLong(2, id);
                        ps.setLong(3, id);
                        ps.setObject(4, receiver);
                        ps.setObject(5, receiver);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                candidates.add(
                                        new Bottle(
                                                rs.getLong(1),
                                                UUID.fromString(rs.getString(2)),
                                                rs.getString(3),
                                                DbClock.at(c, rs.getTimestamp(4))));
                            }
                        }
                    }
                    for (Bottle b : candidates) {
                        if (friends.contains(b.sender())) {
                            continue;
                        }
                        // One bottle a day per receiver (the give row is the daily claim)
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "INSERT IGNORE INTO social_give (giver, kind, day, target)"
                                                + " VALUES (?, 'bottle_in', ?, ?)")) {
                            ps.setObject(1, receiver);
                            ps.setDate(2, java.sql.Date.valueOf(day));
                            ps.setObject(3, b.sender());
                            if (ps.executeUpdate() == 0) {
                                return Optional.empty();
                            }
                        }
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "UPDATE social_bottle SET receiver = ?, state = 'held',"
                                                + " delivered_at = CURRENT_TIMESTAMP(3) WHERE id = ?"
                                                + " AND state = 'sea'")) {
                            ps.setObject(1, receiver);
                            ps.setLong(2, b.id());
                            if (ps.executeUpdate() == 1) {
                                return Optional.of(b);
                            }
                        }
                        // Someone else took it at the same moment: give the day back
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "DELETE FROM social_give WHERE giver = ? AND kind ="
                                                + " 'bottle_in' AND day = ?")) {
                            ps.setObject(1, receiver);
                            ps.setDate(2, java.sql.Date.valueOf(day));
                            ps.executeUpdate();
                        }
                    }
                    return Optional.empty();
                });
    }

    /** The bottle this player holds (received, not yet answered or dropped). */
    public CompletableFuture<Optional<Bottle>> held(UUID receiver) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT id, sender, body, created_at FROM social_bottle WHERE"
                                            + " receiver = ? AND state = 'held' ORDER BY id LIMIT"
                                            + " 1")) {
                        ps.setObject(1, receiver);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next()
                                    ? Optional.of(
                                            new Bottle(
                                                    rs.getLong(1),
                                                    UUID.fromString(rs.getString(2)),
                                                    rs.getString(3),
                                                    DbClock.at(c, rs.getTimestamp(4))))
                                    : Optional.empty();
                        }
                    }
                });
    }

    public CompletableFuture<Void> dropBottle(long id, UUID receiver) {
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_bottle SET state = 'dropped' WHERE id = ? AND"
                                            + " receiver = ? AND state = 'held'")) {
                        ps.setLong(1, id);
                        ps.setObject(2, receiver);
                        ps.executeUpdate();
                    }
                });
    }

    /**
     * Answers a bottle: a bottle room for the two with the letter as its first message.
     *
     * @return the room, or empty if the bottle is no longer held by this player
     */
    public CompletableFuture<Optional<Long>> answerBottle(long id, UUID receiver) {
        return db.async(
                c -> {
                    UUID sender;
                    String body;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT sender, body FROM social_bottle WHERE id = ? AND"
                                            + " receiver = ? AND state = 'held' FOR UPDATE")) {
                        ps.setLong(1, id);
                        ps.setObject(2, receiver);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                return Optional.empty();
                            }
                            sender = UUID.fromString(rs.getString(1));
                            body = rs.getString(2);
                        }
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_bottle SET state = 'answered' WHERE id = ?")) {
                        ps.setLong(1, id);
                        ps.executeUpdate();
                    }
                    long room = TalkStore.dm(c, Pair.of(sender, receiver), TalkStore.BOTTLE);
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_message (room, sender, kind, body) VALUES"
                                            + " (?, ?, ?, ?)")) {
                        ps.setLong(1, room);
                        ps.setObject(2, sender);
                        ps.setString(3, TalkStore.TEXT);
                        ps.setString(4, body);
                        ps.executeUpdate();
                    }
                    return Optional.of(room);
                });
    }
}
