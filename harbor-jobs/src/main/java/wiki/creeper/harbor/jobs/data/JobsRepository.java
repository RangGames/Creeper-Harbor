package wiki.creeper.harbor.jobs.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.jobs.api.CapstoneState;

/** skill_alloc · jobs_state SQL. Callers open transactions. */
public final class JobsRepository {

    private JobsRepository() {}

    public static int rank(Connection c, UUID player, SeasonId season, SkillId node)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT `rank` FROM skill_alloc WHERE uuid = ? AND season = ? AND node_id = ?")) {
            ps.setString(1, player.toString());
            ps.setInt(2, season.value());
            ps.setString(3, node.toString());
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static JobsData load(Connection c, UUID uuid, SeasonId season) throws SQLException {
        Map<SkillId, Integer> skills = new HashMap<>();
        Map<SkillId, Long> paid = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT node_id, `rank`, invested FROM skill_alloc WHERE uuid = ? AND season = ?")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        SkillId node = SkillId.parse(rs.getString(1));
                        skills.put(node, rs.getInt(2));
                        paid.put(node, rs.getLong(3));
                    } catch (IllegalArgumentException e) {
                        // Ignore malformed rows (nodes removed from content are refunded after
                        // join)
                    }
                }
            }
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT overflow_exp, free_reset_used, capstone_used_at, capstone_week, capstone_week_uses,"
                                + " tier_first_q4, tier_first_q5, line_changed_at, join_bonus_given"
                                + " FROM jobs_state WHERE uuid = ? AND season = ?")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return JobsData.EMPTY.withSkills(skills, paid);
                }
                Timestamp used = rs.getTimestamp(3);
                Timestamp lineChanged = rs.getTimestamp(8);
                return new JobsData(
                        skills,
                        paid,
                        rs.getLong(1),
                        rs.getBoolean(2),
                        used == null ? null : used.toInstant(),
                        rs.getInt(4),
                        rs.getInt(5),
                        rs.getBoolean(6),
                        rs.getBoolean(7),
                        lineChanged == null ? null : lineChanged.toInstant(),
                        rs.getBoolean(9));
            }
        }
    }

    /** Resolve legacy week zero in memory without saving a stale login snapshot. */
    public static JobsData loadForPlay(Connection c, UUID uuid, SeasonId season, HarborTime time)
            throws SQLException {
        JobsData data = load(c, uuid, season);
        if (data.capstoneWeek() != 0) return data;
        int week = CapstoneState.weekKey(time);
        if (week >= 0) return data;
        Instant fallback = data.capstoneWeekUses() > 0 ? data.capstoneUsedAt() : null;
        if (!legacyBigDealUsed(c, uuid, season, time.nextWeeklyReset(), fallback)) return data;
        return data.withCapstoneUse(
                data.capstoneUsedAt(), week, Math.max(1, data.capstoneWeekUses()));
    }

    /**
     * Line resets clear the timestamp. The paid sale is authoritative even if saving uses failed.
     */
    public static boolean legacyBigDealUsed(
            Connection c, UUID uuid, SeasonId season, ZonedDateTime end, @Nullable Instant fallback)
            throws SQLException {
        Instant paid = fallback;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT UNIX_TIMESTAMP(created_at) * 1000 FROM ledger"
                                + " WHERE uuid = ? AND currency = 'GOLD' AND reason = 'BIG_DEAL_SELL'"
                                + " AND ref_id = ?")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, CapstoneState.bigDealRef(uuid, season.value(), 0));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) paid = Instant.ofEpochMilli(rs.getLong(1));
            }
        }
        return paid != null
                && !paid.isBefore(end.minusWeeks(1).toInstant())
                && paid.isBefore(end.toInstant());
    }

    /** Never overwrite transactional fields from an older quit or auto-save snapshot. */
    public static void saveState(Connection c, UUID uuid, SeasonId season, JobsData data)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO jobs_state (uuid, season, overflow_exp, tier_first_q4, tier_first_q5, join_bonus_given)"
                                + " VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE overflow_exp = VALUES(overflow_exp),"
                                + " tier_first_q4 = VALUES(tier_first_q4), tier_first_q5 = VALUES(tier_first_q5),"
                                + " join_bonus_given = VALUES(join_bonus_given)")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            ps.setLong(3, data.overflowExp());
            ps.setBoolean(4, data.tierFirstQ4());
            ps.setBoolean(5, data.tierFirstQ5());
            ps.setBoolean(6, data.joinBonusGiven());
            ps.executeUpdate();
        }
    }

    private static void lockState(Connection c, UUID uuid, SeasonId season) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO jobs_state (uuid, season) VALUES (?, ?) ON DUPLICATE KEY UPDATE season = season")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            ps.executeUpdate();
        }
    }

    public static void useFreeReset(Connection c, UUID uuid, SeasonId season) throws SQLException {
        lockState(c, uuid, season);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE jobs_state SET free_reset_used = TRUE WHERE uuid = ? AND season = ? AND free_reset_used = FALSE")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            if (ps.executeUpdate() != 1) throw new SQLException("이미 이번 시즌 무료 초기화를 사용했습니다.");
        }
    }

    /** Recheck the quoted line and cooldown under the same locks as the gold and refund. */
    public static void switchLine(
            Connection c,
            UUID uuid,
            SeasonId season,
            JobLine from,
            JobLine to,
            JobTier tier,
            Instant at,
            Duration cooldown)
            throws SQLException {
        if (from == to || tier == JobTier.FIRST) throw new SQLException("변경할 수 없는 직업 계열입니다.");
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE player_season SET job_line = ? WHERE uuid = ? AND season = ? AND job_line = ? AND job_tier = ?")) {
            ps.setString(1, to.key());
            ps.setString(2, uuid.toString());
            ps.setInt(3, season.value());
            ps.setString(4, from.key());
            ps.setInt(5, tier.level());
            if (ps.executeUpdate() != 1) throw new SQLException("직업 계열이나 전직 단계가 변경되었습니다.");
        }
        lockState(c, uuid, season);
        if (cooldown.isPositive()) {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "SELECT line_changed_at FROM jobs_state WHERE uuid = ? AND season = ? FOR UPDATE")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, season.value());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new SQLException("직업 기록이 없습니다.");
                    Timestamp last = rs.getTimestamp(1);
                    if (last != null && at.isBefore(last.toInstant().plus(cooldown)))
                        throw new SQLException("직업 계열 변경 대기 중입니다.");
                }
            }
        }
        changeLine(c, uuid, season, at);
    }

    public static void changeLine(Connection c, UUID uuid, SeasonId season, Instant at)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO jobs_state (uuid, season, line_changed_at) VALUES (?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE line_changed_at = VALUES(line_changed_at), capstone_used_at = NULL")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            ps.setTimestamp(3, Timestamp.from(at));
            ps.executeUpdate();
        }
    }

    public static void saveUse(Connection c, UUID uuid, SeasonId season, JobsData data)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO jobs_state (uuid, season, capstone_used_at, capstone_week, capstone_week_uses)"
                                + " VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE capstone_used_at = VALUES(capstone_used_at),"
                                + " capstone_week = VALUES(capstone_week), capstone_week_uses = VALUES(capstone_week_uses)")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, season.value());
            Instant used = data.capstoneUsedAt();
            if (used == null) ps.setNull(3, Types.TIMESTAMP);
            else ps.setTimestamp(3, Timestamp.from(used));
            ps.setInt(4, data.capstoneWeek());
            ps.setInt(5, data.capstoneWeekUses());
            ps.executeUpdate();
        }
    }

    /**
     * Sets a node's rank and adds the mulbineul paid for it to the node's invested total (used to
     * refund nodes removed from content, docs 20 2.4).
     */
    public static void setRank(
            Connection c, UUID uuid, SeasonId season, SkillId node, int rank, long cost)
            throws SQLException {
        if (rank == 1) {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "INSERT INTO skill_alloc (uuid, season, node_id, `rank`, invested) VALUES (?, ?, ?, 1, ?)")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, season.value());
                ps.setString(3, node.toString());
                ps.setLong(4, cost);
                ps.executeUpdate();
            }
            return;
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE skill_alloc SET invested = IF(invested = 0, `rank` * ?, invested) + ?, `rank` = ?"
                                + " WHERE uuid = ? AND season = ? AND node_id = ? AND `rank` = ?")) {
            ps.setLong(1, cost);
            ps.setLong(2, cost);
            ps.setInt(3, rank);
            ps.setString(4, uuid.toString());
            ps.setInt(5, season.value());
            ps.setString(6, node.toString());
            ps.setInt(7, rank - 1);
            if (ps.executeUpdate() != 1) throw new SQLException("투자 전 스킬 등급이 변경되었습니다: " + node);
        }
    }

    /** Recorded invested mulbineul per node (0 for rows written before the column existed). */
    public static Map<SkillId, Long> invested(
            Connection c, UUID uuid, SeasonId season, Collection<SkillId> nodes)
            throws SQLException {
        Map<SkillId, Long> result = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT invested FROM skill_alloc WHERE uuid = ? AND season = ? AND node_id = ?")) {
            for (SkillId node : nodes) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, season.value());
                ps.setString(3, node.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    result.put(node, rs.next() ? rs.getLong(1) : 0L);
                }
            }
        }
        return result;
    }

    public static void deleteNodes(
            Connection c, UUID uuid, SeasonId season, Collection<SkillId> nodes)
            throws SQLException {
        deleteNodes(c, uuid, season, nodes, null);
    }

    /**
     * Reject a stale refund if another transaction changed the rank or the amount actually paid.
     */
    public static void deleteNodes(
            Connection c,
            UUID uuid,
            SeasonId season,
            Collection<SkillId> nodes,
            @Nullable JobsData expected)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "DELETE FROM skill_alloc WHERE uuid = ? AND season = ? AND node_id = ?"
                                + (expected == null ? "" : " AND `rank` = ? AND invested = ?"))) {
            for (SkillId node : nodes) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, season.value());
                ps.setString(3, node.toString());
                if (expected != null) {
                    ps.setInt(4, expected.rank(node));
                    ps.setLong(5, expected.invested().getOrDefault(node, 0L));
                }
                ps.addBatch();
            }
            for (int affected : ps.executeBatch()) {
                if (affected == 0) throw new SQLException("이미 초기화된 스킬입니다.");
            }
        }
    }

    /**
     * Job advancement and line change: updates tier and line in player_season (Core table) in the
     * same transaction.
     */
    public static void updateJob(
            Connection c, UUID uuid, SeasonId season, @Nullable JobLine line, JobTier tier)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE player_season SET job_line = ?, job_tier = ? WHERE uuid = ? AND season = ?")) {
            if (line == null) {
                ps.setNull(1, Types.VARCHAR);
            } else {
                ps.setString(1, line.key());
            }
            ps.setInt(2, tier.level());
            ps.setString(3, uuid.toString());
            ps.setInt(4, season.value());
            ps.executeUpdate();
        }
    }
}
