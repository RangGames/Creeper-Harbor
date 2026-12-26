package wiki.creeper.harbor.quest.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.SeasonId;

/** Shared quest_achievement table. Called off the main thread only. */
public final class AchievementRepository {

    private AchievementRepository() {}

    public static AchievementData load(Connection c, UUID uuid, SeasonId season)
            throws SQLException {
        Map<String, Integer> progress = new HashMap<>();
        Set<String> done = new HashSet<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT achievement, progress, done_at FROM quest_achievement"
                                + " WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String id = rs.getString(1);
                    progress.put(id, rs.getInt(2));
                    if (rs.getTimestamp(3) != null) {
                        done.add(id);
                    }
                }
            }
        }
        // The quest component only loads the current season and carried main quests.
        Set<HarborId> history = new HashSet<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT DISTINCT quest_id FROM quest_progress WHERE uuid = ? AND season <> ? AND state = 'COMPLETED'")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) HarborId.tryParse(rs.getString(1)).ifPresent(history::add);
            }
        }
        return new AchievementData(progress, done, history);
    }

    /** Counted progress (write-behind). Never touches a row that is already done. */
    public static void saveProgress(Connection c, UUID uuid, String id, int value)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO quest_achievement (uuid, achievement, progress) VALUES (?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE progress ="
                                + " IF(done_at IS NULL, GREATEST(progress, VALUES(progress)), progress)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, id);
            ps.setInt(3, value);
            ps.executeUpdate();
        }
    }

    /** Idempotent upsert. Backfilling many records must preserve their first completion times. */
    public static void saveDone(Connection c, UUID uuid, Map<String, Integer> earned)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO quest_achievement (uuid, achievement, progress, done_at)"
                                + " VALUES (?, ?, ?, CURRENT_TIMESTAMP(3))"
                                + " ON DUPLICATE KEY UPDATE progress = GREATEST(progress, VALUES(progress)),"
                                + " done_at = COALESCE(done_at, VALUES(done_at))")) {
            for (var entry : earned.entrySet()) {
                ps.setString(1, uuid.toString());
                ps.setString(2, entry.getKey());
                ps.setInt(3, entry.getValue());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Admin revoke. */
    public static void delete(Connection c, UUID uuid, String id) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "DELETE FROM quest_achievement WHERE uuid = ? AND achievement = ?")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, id);
            ps.executeUpdate();
        }
    }
}
