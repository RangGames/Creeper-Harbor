package wiki.creeper.harbor.boss.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Dungeon tables (V20__dungeon.sql, all proposed): dungeon_run, dungeon_member, dungeon_record. Run
 * from {@code Database.async}, never on the main thread.
 */
public final class DungeonRepository {

    private DungeonRepository() {}

    /** Where a member goes back to after the run (world is the content world ID or name). */
    public record ReturnPoint(String world, double x, double y, double z, float yaw, float pitch) {}

    /** One member row. */
    public record Member(UUID uuid, String entryKey, int entryWeek, ReturnPoint back) {}

    /** A RUNNING run left behind by a crash, with its members (refunds and returns). */
    public record Aborted(UUID run, List<Member> members) {}

    public static void insertRun(
            Connection c,
            UUID run,
            String dungeon,
            int season,
            String server,
            int cell,
            UUID leader,
            List<Member> members,
            Instant started)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO dungeon_run (run_id, dungeon_id, season, server, cell, leader,"
                                + " party_size, state, room, started_at) VALUES (?, ?, ?, ?, ?, ?,"
                                + " ?, 'RUNNING', 0, ?)")) {
            ps.setString(1, run.toString());
            ps.setString(2, dungeon);
            ps.setInt(3, season);
            ps.setString(4, server);
            ps.setInt(5, cell);
            ps.setString(6, leader.toString());
            ps.setInt(7, members.size());
            ps.setTimestamp(8, Timestamp.from(started));
            ps.executeUpdate();
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO dungeon_member (run_id, uuid, season, entry_key, entry_week,"
                                + " ret_world, ret_x, ret_y, ret_z, ret_yaw, ret_pitch) VALUES (?,"
                                + " ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (Member m : members) {
                ps.setString(1, run.toString());
                ps.setString(2, m.uuid().toString());
                ps.setInt(3, season);
                ps.setString(4, m.entryKey());
                ps.setInt(5, m.entryWeek());
                ps.setString(6, m.back().world());
                ps.setDouble(7, m.back().x());
                ps.setDouble(8, m.back().y());
                ps.setDouble(9, m.back().z());
                ps.setFloat(10, m.back().yaw());
                ps.setFloat(11, m.back().pitch());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Async room writes may arrive out of order, including after the run ends. */
    public static void updateRoom(Connection c, UUID run, int room) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE dungeon_run SET room = GREATEST(room, ?) WHERE run_id = ?")) {
            ps.setInt(1, room);
            ps.setString(2, run.toString());
            ps.executeUpdate();
        }
    }

    /**
     * Closes the run (only if still RUNNING).
     *
     * @return whether this call closed it
     */
    public static boolean endRun(Connection c, UUID run, String state, long durationMs)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE dungeon_run SET state = ?, ended_at = CURRENT_TIMESTAMP(3),"
                                + " duration_ms = ? WHERE run_id = ? AND state = 'RUNNING'")) {
            ps.setString(1, state);
            ps.setLong(2, durationMs);
            ps.setString(3, run.toString());
            if (ps.executeUpdate() != 1) {
                return false;
            }
        }
        // Win the state transition first. A rollback also rolls back every restored entry.
        if ("ABORTED".equals(state)) {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "UPDATE weekly_counter w JOIN dungeon_member m"
                                    + " ON w.uuid = m.uuid AND w.season = m.season"
                                    + " AND w.week = m.entry_week AND w.`key` = m.entry_key"
                                    + " SET w.count = w.count - 1 WHERE m.run_id = ?"
                                    + " AND m.entry_key <> '' AND m.rewarded = FALSE AND w.count > 0")) {
                ps.setString(1, run.toString());
                ps.executeUpdate();
            }
        }
        return true;
    }

    /**
     * Marks the member rewarded (0 → 1). The reward is granted in the same transaction only when
     * this returns true, so a retry never pays twice.
     */
    public static boolean markRewarded(Connection c, UUID run, UUID player) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE dungeon_member m JOIN dungeon_run r ON r.run_id = m.run_id"
                                + " SET m.rewarded = TRUE WHERE m.run_id = ? AND m.uuid = ?"
                                + " AND m.rewarded = FALSE AND r.state = 'CLEARED'")) {
            ps.setString(1, run.toString());
            ps.setString(2, player.toString());
            return ps.executeUpdate() == 1;
        }
    }

    /**
     * Adds one clear to the season record and keeps the best time.
     *
     * @return the previous best time (empty if none)
     */
    public static Optional<Long> recordClear(
            Connection c, String dungeon, UUID player, int season, long durationMs)
            throws SQLException {
        @Nullable Long previous = null;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT best_ms FROM dungeon_record WHERE dungeon_id = ? AND uuid = ? AND"
                                + " season = ? FOR UPDATE")) {
            ps.setString(1, dungeon);
            ps.setString(2, player.toString());
            ps.setInt(3, season);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long v = rs.getLong(1);
                    previous = rs.wasNull() ? null : v;
                }
            }
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO dungeon_record (dungeon_id, uuid, season, clears, best_ms)"
                                + " VALUES (?, ?, ?, 1, ?) ON DUPLICATE KEY UPDATE clears = clears"
                                + " + 1, best_ms = IF(best_ms IS NULL OR VALUES(best_ms) < best_ms,"
                                + " VALUES(best_ms), best_ms)")) {
            ps.setString(1, dungeon);
            ps.setString(2, player.toString());
            ps.setInt(3, season);
            ps.setLong(4, durationMs);
            ps.executeUpdate();
        }
        return Optional.ofNullable(previous);
    }

    /** Season best times for a dungeon (fastest first). */
    public static List<Best> top(Connection c, String dungeon, int season, int limit)
            throws SQLException {
        List<Best> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT r.uuid, COALESCE(p.name, r.uuid), r.best_ms, r.clears FROM"
                                + " dungeon_record r LEFT JOIN players p ON p.uuid = r.uuid WHERE"
                                + " r.dungeon_id = ? AND r.season = ? AND r.best_ms IS NOT NULL"
                                + " ORDER BY r.best_ms ASC LIMIT ?")) {
            ps.setString(1, dungeon);
            ps.setInt(2, season);
            ps.setInt(3, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new Best(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    rs.getLong(3),
                                    rs.getInt(4)));
                }
            }
        }
        return out;
    }

    /** One record line. */
    public record Best(UUID uuid, String name, long bestMs, int clears) {}

    /**
     * Closes RUNNING runs left on this server as ABORTED (restart after an abnormal shutdown) and
     * returns their members for refunds and returns.
     */
    public static List<Aborted> abortRunning(Connection c, String server) throws SQLException {
        List<UUID> runs = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT run_id FROM dungeon_run WHERE server = ? AND state = 'RUNNING'"
                                + " FOR UPDATE")) {
            ps.setString(1, server);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    runs.add(UUID.fromString(rs.getString(1)));
                }
            }
        }
        List<Aborted> out = new ArrayList<>();
        for (UUID run : runs) {
            if (endRun(c, run, "ABORTED", 0)) {
                out.add(new Aborted(run, members(c, run)));
            }
        }
        return out;
    }

    private static List<Member> members(Connection c, UUID run) throws SQLException {
        List<Member> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT uuid, entry_key, entry_week, ret_world, ret_x, ret_y, ret_z,"
                                + " ret_yaw, ret_pitch FROM dungeon_member WHERE run_id = ?")) {
            ps.setString(1, run.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new Member(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    rs.getInt(3),
                                    new ReturnPoint(
                                            rs.getString(4),
                                            rs.getDouble(5),
                                            rs.getDouble(6),
                                            rs.getDouble(7),
                                            rs.getFloat(8),
                                            rs.getFloat(9))));
                }
            }
        }
        return out;
    }

    /**
     * Return point of the player's most recent ended run on this server (a player who logs back in
     * inside the dungeon world after the run is gone).
     */
    public static Optional<ReturnPoint> lastReturn(Connection c, UUID player, String server)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT m.ret_world, m.ret_x, m.ret_y, m.ret_z, m.ret_yaw, m.ret_pitch"
                                + " FROM dungeon_member m JOIN dungeon_run r ON r.run_id ="
                                + " m.run_id WHERE m.uuid = ? AND r.server = ? ORDER BY"
                                + " r.started_at DESC LIMIT 1")) {
            ps.setString(1, player.toString());
            ps.setString(2, server);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(
                        new ReturnPoint(
                                rs.getString(1),
                                rs.getDouble(2),
                                rs.getDouble(3),
                                rs.getDouble(4),
                                rs.getFloat(5),
                                rs.getFloat(6)));
            }
        }
    }
}
