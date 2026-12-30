package wiki.creeper.harbor.collection.data;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.item.FishLedger;

/** housing_display SQL (personal aquarium display, immediate writes). */
public final class DisplayRepository {

    private DisplayRepository() {}

    public static List<DisplaySlot> load(Connection c, long plotId) throws SQLException {
        List<DisplaySlot> result = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT d.slot, fish_id, size, quality, first_caught, t.theme,d.specimen FROM housing_display d LEFT JOIN housing_tank_theme t USING (plot_id, slot)"
                                + " WHERE d.plot_id = ? ORDER BY d.slot")) {
            ps.setLong(1, plotId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int slot = rs.getInt(1);
                    String rawFish = rs.getString(2);
                    double size = rs.getBigDecimal(3).doubleValue();
                    int quality = rs.getInt(4);
                    Timestamp first = rs.getTimestamp(5);
                    String rawTheme = rs.getString(6);
                    try {
                        result.add(
                                new DisplaySlot(
                                        slot,
                                        FishId.parse(rawFish),
                                        size,
                                        quality,
                                        first == null ? Instant.EPOCH : first.toInstant(),
                                        rawTheme == null
                                                ? null
                                                : HarborId.tryParse(rawTheme).orElse(null),
                                        rs.getString(7) != null));
                    } catch (IllegalArgumentException e) {
                        // Skip malformed rows (when a species ID changed in content)
                    }
                }
            }
        }
        return result;
    }

    private static void release(Connection c, long plot, int slot) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT owner,specimen,specimen_data,specimen_season FROM housing_display WHERE plot_id=? AND (slot=? OR ?=-1) AND specimen IS NOT NULL FOR UPDATE")) {
            q.setLong(1, plot);
            q.setInt(2, slot);
            q.setInt(3, slot);
            try (var rs = q.executeQuery()) {
                while (rs.next()) {
                    UUID owner = UUID.fromString(rs.getString(1)),
                            uid = UUID.fromString(rs.getString(2));
                    if (!FishLedger.transition(
                            c, uid, FishLedger.State.DISPLAYED, FishLedger.State.ACTIVE))
                        throw new SQLException("Specimen is not on display");
                    if (!wiki.creeper.harbor.core.api.mail.MailManager.insert(
                            c,
                            owner,
                            rs.getInt(4),
                            "item",
                            rs.getBytes(3),
                            0,
                            "tank_return",
                            UUID.randomUUID().toString(),
                            false,
                            null)) throw new SQLException("Specimen return failed");
                }
            }
        }
    }

    public static void deposit(
            Connection c,
            long plot,
            UUID owner,
            DisplaySlot slot,
            UUID uid,
            byte[] data,
            int season)
            throws SQLException {
        if (!FishLedger.transition(c, uid, FishLedger.State.ACTIVE, FishLedger.State.DISPLAYED))
            throw new SQLException("Specimen already used");
        upsert(c, plot, owner, slot);
        try (var ps =
                c.prepareStatement(
                        "UPDATE housing_display SET specimen=?,specimen_data=?,specimen_season=? WHERE plot_id=? AND slot=?")) {
            ps.setString(1, uid.toString());
            ps.setBytes(2, data);
            ps.setInt(3, season);
            ps.setLong(4, plot);
            ps.setInt(5, slot.slot());
            if (ps.executeUpdate() != 1) throw new SQLException("Missing display slot");
        }
    }

    /** Displays in a slot (keeps the theme). */
    public static void upsert(Connection c, long plotId, UUID owner, DisplaySlot slot)
            throws SQLException {
        release(c, plotId, slot.slot());
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO housing_display (plot_id, slot, fish_id, size, quality, first_caught, owner)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE specimen=NULL,specimen_data=NULL,specimen_season=NULL,fish_id = VALUES(fish_id),"
                                + " size = VALUES(size), quality = VALUES(quality), first_caught = VALUES(first_caught),"
                                + " owner = VALUES(owner), updated_at = CURRENT_TIMESTAMP(3)")) {
            ps.setLong(1, plotId);
            ps.setInt(2, slot.slot());
            ps.setString(3, slot.fish().toString());
            ps.setBigDecimal(4, BigDecimal.valueOf(slot.size()).setScale(1, RoundingMode.HALF_UP));
            ps.setInt(5, slot.quality());
            ps.setTimestamp(6, Timestamp.from(slot.firstCaught()));
            ps.setString(7, owner.toString());
            ps.executeUpdate();
        }
    }

    /** Called inside the transaction that retires or reassigns this plot. */
    public static void clearPlot(Connection c, long plotId) throws SQLException {
        release(c, plotId, -1);
        try (var ps = c.prepareStatement("DELETE FROM housing_tank_theme WHERE plot_id=?")) {
            ps.setLong(1, plotId);
            ps.executeUpdate();
        }
        try (var ps = c.prepareStatement("DELETE FROM housing_display WHERE plot_id=?")) {
            ps.setLong(1, plotId);
            ps.executeUpdate();
        }
    }

    public static boolean delete(Connection c, long plotId, int slot) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("DELETE FROM housing_display WHERE plot_id = ? AND slot = ?")) {
            release(c, plotId, slot);
            ps.setLong(1, plotId);
            ps.setInt(2, slot);
            return ps.executeUpdate() == 1;
        }
    }

    public static java.util.Map<Integer, HarborId> themes(Connection c, long plotId)
            throws SQLException {
        var result = new java.util.TreeMap<Integer, HarborId>();
        try (var ps =
                c.prepareStatement(
                        "SELECT slot,theme FROM housing_tank_theme WHERE plot_id=? ORDER BY slot")) {
            ps.setLong(1, plotId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    int slot = rs.getInt(1);
                    HarborId.tryParse(rs.getString(2)).ifPresent(id -> result.put(slot, id));
                }
            }
        }
        return result;
    }

    public static boolean setTheme(Connection c, long plotId, int slot, @Nullable HarborId theme)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        theme == null
                                ? "DELETE FROM housing_tank_theme WHERE plot_id=? AND slot=?"
                                : "INSERT INTO housing_tank_theme (plot_id,slot,theme) VALUES (?,?,?) ON DUPLICATE KEY UPDATE theme=VALUES(theme)")) {
            ps.setLong(1, plotId);
            ps.setInt(2, slot);
            if (theme != null) ps.setString(3, theme.toString());
            ps.executeUpdate();
            return true;
        }
    }

    /** Consolidate legacy per-fish themes and remove excess cosmetic themes. */
    public static void reconcileThemes(
            Connection c,
            long plotId,
            java.util.Map<Integer, HarborId> original,
            java.util.Map<Integer, HarborId> chosen)
            throws SQLException {
        for (var entry : chosen.entrySet()) {
            int slot = entry.getKey();
            if (!entry.getValue().equals(original.get(slot)))
                setTheme(c, plotId, slot, entry.getValue());
        }
        for (int slot : original.keySet()) {
            if (!chosen.containsKey(slot)) setTheme(c, plotId, slot, null);
        }
    }
}
