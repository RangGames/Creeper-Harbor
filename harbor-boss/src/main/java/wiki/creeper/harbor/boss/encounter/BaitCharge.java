package wiki.creeper.harbor.boss.encounter;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;

/**
 * One unresolved summon charge (proposed). Core snapshots this player PDC entry in the same
 * inventory row as the missing item. Never replace an outstanding charge with a new one.
 */
record BaitCharge(UUID encounter, UUID leader, int season, ItemId item) {
    private static final NamespacedKey KEY = new NamespacedKey("harbor", "boss_bait_charge");

    enum Resolution {
        RUNNING,
        SPENT,
        REFUNDED
    }

    String encode() {
        return season + ":" + encounter + ":" + leader + ":" + item;
    }

    static BaitCharge decode(String text, UUID owner) {
        String[] parts = text.split(":", 4);
        if (parts.length != 4 || !owner.toString().equals(parts[2])) {
            throw new IllegalArgumentException("Invalid summon charge");
        }
        return new BaitCharge(
                UUID.fromString(parts[1]),
                owner,
                Integer.parseInt(parts[0]),
                new ItemId(HarborId.parse(parts[3])));
    }

    static boolean pending(Player player) {
        return player.getPersistentDataContainer().has(KEY);
    }

    static BaitCharge read(Player player) {
        String value = player.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        if (value == null) throw new IllegalArgumentException("Missing summon charge");
        return decode(value, player.getUniqueId());
    }

    void mark(Player player) {
        player.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, encode());
    }

    void clear(Player player) {
        var pdc = player.getPersistentDataContainer();
        if (encode().equals(pdc.get(KEY, PersistentDataType.STRING))) pdc.remove(KEY);
    }

    /** Only a persisted charge can authorize a refund. Lock the encounter before its receipt. */
    Resolution resolve(Connection c, int currentSeason) throws SQLException {
        if (season < 1 || season > currentSeason) throw new SQLException("Invalid charge season");
        String state = state(c, "boss_encounter");
        boolean archived = state == null && season < currentSeason;
        if (archived) {
            // Never mistake an unreadable archive or old victory for an unrecorded departure.
            state = state(c, "archive_s" + season + ".boss_encounter");
        }
        if ("CLEARED".equals(state) || "FAILED".equals(state)) return Resolution.SPENT;
        if (paid(c, encounter, archived ? season : 0)) return Resolution.SPENT;
        if ("RUNNING".equals(state)) return Resolution.RUNNING;
        if (state != null && !"ABORTED".equals(state)) {
            throw new SQLException("Unknown summon encounter state");
        }
        refund(c, encounter, leader, item);
        // At READ COMMITTED a missing encounter row does not take a gap lock. Check again
        // under the receipt lock before committing a refund against an absent departure.
        if (state == null && state(c, "boss_encounter") != null) {
            throw new SQLException("Concurrent summon launch");
        }
        return Resolution.REFUNDED;
    }

    private @Nullable String state(Connection c, String table) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT state, leader, summon_item, season FROM "
                                + table
                                + " WHERE encounter_id = ? FOR UPDATE")) {
            ps.setString(1, encounter.toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                if (!leader.toString().equals(rs.getString(2))
                        || !item.toString().equals(rs.getString(3))
                        || season != rs.getInt(4)) {
                    throw new SQLException("Mismatched summon charge");
                }
                return rs.getString(1);
            }
        }
    }

    /**
     * The final state and individual payouts commit separately. If the former failed while a
     * participant was paid, crash recovery must not also return the summoner's bait.
     */
    static boolean paid(Connection c, UUID encounter, int archiveSeason) throws SQLException {
        String schema = archiveSeason > 0 ? "archive_s" + archiveSeason + "." : "";
        try (var ps =
                c.prepareStatement(
                        "SELECT 1 FROM "
                                + schema
                                + "boss_participation WHERE encounter_id = ? AND rewarded = 1 LIMIT"
                                + " 1 FOR UPDATE")) {
            ps.setString(1, encounter.toString());
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    static void refund(Connection c, UUID encounter, UUID leader, ItemId item) throws SQLException {
        BossRepository.insertPendingIgnore(
                c,
                new PendingReward(
                        PendingReward.idFor(encounter, leader, "refund"),
                        encounter,
                        leader,
                        "refund",
                        List.of(new PendingReward.Entry("item", item.toString(), 1, null))));
    }

    /** A delayed departure must not launch a fight after another session refunded its charge. */
    static void checkUnrefunded(Connection c, UUID encounter, UUID leader) throws SQLException {
        try (var ps =
                c.prepareStatement("SELECT id FROM boss_reward_pending WHERE id = ? FOR UPDATE")) {
            ps.setString(1, PendingReward.idFor(encounter, leader, "refund").toString());
            try (var rs = ps.executeQuery()) {
                if (rs.next()) throw new SQLException("Summon charge already refunded");
            }
        }
    }
}
