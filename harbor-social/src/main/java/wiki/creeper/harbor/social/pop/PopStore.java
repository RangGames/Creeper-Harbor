package wiki.creeper.harbor.social.pop;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.Database;

/** Hearts, praise cards and fans (tables social_give, social_praise, social_fan). */
public final class PopStore {

    /** Praise card kinds (messages social.praise.kinds.*). */
    public static final List<String> PRAISE_KINDS =
            List.of("kind", "angler", "chef", "fashion", "funny");

    /** Outcome of a heart or a praise card. */
    public enum GiveResult {
        OK,
        ALREADY_TODAY,
        SELF,
        TOO_NEW
    }

    /** One line of the weekly ranking. */
    public record Rank(UUID uuid, String name, int hearts) {}

    private final Database db;

    public PopStore(Database db) {
        this.db = db;
    }

    private static long playSeconds(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT playtime FROM players WHERE uuid = ?")) {
            ps.setObject(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Records the day's give; false if this kind was already given today. */
    private static boolean claimDay(
            Connection c, UUID giver, String kind, LocalDate day, UUID target, String detail)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO social_give (giver, kind, day, target, detail) VALUES (?, ?,"
                                + " ?, ?, ?)")) {
            ps.setObject(1, giver);
            ps.setString(2, kind);
            ps.setDate(3, Date.valueOf(day));
            ps.setObject(4, target);
            ps.setString(5, detail);
            ps.executeUpdate();
            return true;
        } catch (SQLIntegrityConstraintViolationException already) {
            return false;
        }
    }

    public CompletableFuture<GiveResult> heart(
            UUID giver, UUID target, LocalDate day, long minPlaySeconds) {
        if (giver.equals(target)) {
            return CompletableFuture.completedFuture(GiveResult.SELF);
        }
        return db.async(
                c -> {
                    if (playSeconds(c, giver) < minPlaySeconds) {
                        return GiveResult.TOO_NEW;
                    }
                    if (!claimDay(c, giver, "heart", day, target, "")) {
                        return GiveResult.ALREADY_TODAY;
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_profile (uuid, hearts) VALUES (?, 1) ON"
                                            + " DUPLICATE KEY UPDATE hearts = hearts + 1")) {
                        ps.setObject(1, target);
                        ps.executeUpdate();
                    }
                    return GiveResult.OK;
                });
    }

    public CompletableFuture<GiveResult> praise(
            UUID giver, UUID target, String kind, LocalDate day, long minPlaySeconds) {
        if (giver.equals(target)) {
            return CompletableFuture.completedFuture(GiveResult.SELF);
        }
        return db.async(
                c -> {
                    if (playSeconds(c, giver) < minPlaySeconds) {
                        return GiveResult.TOO_NEW;
                    }
                    if (!claimDay(c, giver, "praise", day, target, kind)) {
                        return GiveResult.ALREADY_TODAY;
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_praise (uuid, kind, count) VALUES (?, ?,"
                                            + " 1) ON DUPLICATE KEY UPDATE count = count + 1")) {
                        ps.setObject(1, target);
                        ps.setString(2, kind);
                        ps.executeUpdate();
                    }
                    return GiveResult.OK;
                });
    }

    /**
     * Becomes a fan, or stops being one.
     *
     * @return true if now a fan
     */
    public CompletableFuture<Boolean> toggleFan(UUID fan, UUID star) {
        return changeFan(fan, star, null).thenApply(FanChange::active);
    }

    /** Applies only the state the player confirmed. Returns false if it already applied. */
    public CompletableFuture<Boolean> setFan(UUID fan, UUID star, boolean desired) {
        return changeFan(fan, star, desired).thenApply(FanChange::changed);
    }

    private record FanChange(boolean active, boolean changed) {}

    private CompletableFuture<FanChange> changeFan(UUID fan, UUID star, @Nullable Boolean desired) {
        return db.async(
                c -> {
                    boolean removed = false;
                    if (!Boolean.TRUE.equals(desired)) {
                        try (var ps =
                                c.prepareStatement(
                                        "DELETE FROM social_fan WHERE fan = ? AND star = ?")) {
                            ps.setObject(1, fan);
                            ps.setObject(2, star);
                            removed = ps.executeUpdate() > 0;
                        }
                        if (!removed && Boolean.FALSE.equals(desired))
                            return new FanChange(false, false);
                    }
                    if (!removed) {
                        try (var ps =
                                c.prepareStatement(
                                        "INSERT IGNORE INTO social_fan (fan, star) VALUES (?, ?)")) {
                            ps.setObject(1, fan);
                            ps.setObject(2, star);
                            if (ps.executeUpdate() == 0) return new FanChange(true, false);
                        }
                    }
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO social_profile (uuid, fans) VALUES (?, ?) ON"
                                            + " DUPLICATE KEY UPDATE fans = GREATEST(0, fans + ?)")) {
                        ps.setObject(1, star);
                        ps.setInt(2, removed ? 0 : 1);
                        ps.setInt(3, removed ? -1 : 1);
                        ps.executeUpdate();
                    }
                    return new FanChange(!removed, true);
                });
    }

    public CompletableFuture<Boolean> isFan(UUID fan, UUID star) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT 1 FROM social_fan WHERE fan = ? AND star = ?")) {
                        ps.setObject(1, fan);
                        ps.setObject(2, star);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next();
                        }
                    }
                });
    }

    public CompletableFuture<List<UUID>> fansOf(UUID star) {
        return db.async(
                c -> {
                    List<UUID> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement("SELECT fan FROM social_fan WHERE star = ?")) {
                        ps.setObject(1, star);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(UUID.fromString(rs.getString(1)));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Hearts received since {@code from} (the week), most first. */
    public CompletableFuture<List<Rank>> top(LocalDate from, int limit) {
        return db.async(
                c -> {
                    List<Rank> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT g.target, p.name, COUNT(*) AS n FROM social_give g"
                                            + " JOIN players p ON p.uuid = g.target WHERE g.kind ="
                                            + " 'heart' AND g.day >= ? GROUP BY g.target, p.name"
                                            + " ORDER BY n DESC, p.name LIMIT ?")) {
                        ps.setDate(1, Date.valueOf(from));
                        ps.setInt(2, limit);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Rank(
                                                UUID.fromString(rs.getString(1)),
                                                rs.getString(2),
                                                rs.getInt(3)));
                            }
                        }
                    }
                    return out;
                });
    }
}
