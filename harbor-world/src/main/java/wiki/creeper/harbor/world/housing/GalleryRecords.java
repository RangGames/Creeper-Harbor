package wiki.creeper.harbor.world.housing;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class GalleryRecords {
    private GalleryRecords() {}

    record Exhibit(String fish, double size, int quality, String story) {}

    record Stop(String owner, Exhibit entry, boolean visited) {}

    record Personal(int runs, int best, int most, int score, int catches) {
        boolean beaten() {
            return score > best || catches > most;
        }

        long scoreTarget() {
            return (long) best + 1;
        }

        long catchTarget() {
            return (long) most + 1;
        }
    }

    static boolean publish(Connection c, UUID owner, @Nullable Exhibit exhibit)
            throws SQLException {
        if (exhibit == null) {
            try (var ps =
                    c.prepareStatement(
                            "UPDATE housing_profile SET exhibit_owner=NULL,exhibit_fish=NULL,exhibit_cm=NULL,exhibit_quality=NULL,exhibit_story=NULL WHERE exhibit_owner=?")) {
                ps.setObject(1, owner);
                return ps.executeUpdate() > 0;
            }
        }
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO housing_profile(plot_id,exhibit_owner,exhibit_fish,exhibit_cm,exhibit_quality,exhibit_story) SELECT p.plot_id,p.owner,?,?,?,? FROM housing_plot p WHERE p.owner=? ON DUPLICATE KEY UPDATE exhibit_owner=VALUES(exhibit_owner),exhibit_fish=VALUES(exhibit_fish),exhibit_cm=VALUES(exhibit_cm),exhibit_quality=VALUES(exhibit_quality),exhibit_story=VALUES(exhibit_story)")) {
            ps.setString(1, exhibit.fish());
            ps.setDouble(2, exhibit.size());
            ps.setInt(3, exhibit.quality());
            ps.setString(4, exhibit.story());
            ps.setObject(5, owner);
            if (ps.executeUpdate() > 0) return true;
        }
        // Some drivers report no changed rows when publishing the same story twice.
        try (var ps = c.prepareStatement("SELECT 1 FROM housing_plot WHERE owner=?")) {
            ps.setObject(1, owner);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    static List<Stop> tour(Connection c, UUID viewer, LocalDate start, boolean mine)
            throws SQLException {
        String gate =
                mine
                        ? "p.owner=?"
                        : "p.owner<>? AND p.visit_policy='PUBLIC' AND NOT EXISTS (SELECT 1 FROM housing_ban b WHERE b.plot_id=p.plot_id AND b.uuid=?)";
        // Proposed: visit three public plots each game week, with a stable rotation per visitor.
        try (var ps =
                c.prepareStatement(
                        "SELECT u.name,f.exhibit_fish,f.exhibit_cm,f.exhibit_quality,f.exhibit_story,EXISTS(SELECT 1 FROM housing_visit v WHERE v.plot_id=p.plot_id AND v.uuid=? AND v.day>=?) FROM housing_profile f JOIN housing_plot p ON p.plot_id=f.plot_id AND p.owner=f.exhibit_owner JOIN players u ON u.uuid=p.owner WHERE "
                                + gate
                                + " ORDER BY CRC32(CONCAT(?,p.plot_id)),p.plot_id LIMIT 3")) {
            ps.setObject(1, viewer);
            ps.setObject(2, start);
            ps.setObject(3, viewer);
            if (!mine) ps.setObject(4, viewer);
            ps.setString(mine ? 4 : 5, viewer + ":" + start + ":");
            List<Stop> rows = new ArrayList<>();
            try (var rs = ps.executeQuery()) {
                while (rs.next())
                    rows.add(
                            new Stop(
                                    rs.getString(1),
                                    new Exhibit(
                                            rs.getString(2),
                                            rs.getDouble(3),
                                            rs.getInt(4),
                                            rs.getString(5)),
                                    rs.getBoolean(6)));
            }
            return List.copyOf(rows);
        }
    }

    static Personal personal(Connection c, UUID player, int season, String active)
            throws SQLException {
        int runs = 0, best = 0, most = 0, score = 0, catches = 0;
        try (var ps =
                c.prepareStatement(
                        "SELECT run_id,score,catches FROM tournament_score WHERE uuid=? AND season=?")) {
            ps.setObject(1, player);
            ps.setInt(2, season);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    runs++;
                    if (active.equals(rs.getString(1))) {
                        score = rs.getInt(2);
                        catches = rs.getInt(3);
                    } else {
                        best = Math.max(best, rs.getInt(2));
                        most = Math.max(most, rs.getInt(3));
                    }
                }
            }
        }
        return new Personal(runs, best, most, score, catches);
    }
}
