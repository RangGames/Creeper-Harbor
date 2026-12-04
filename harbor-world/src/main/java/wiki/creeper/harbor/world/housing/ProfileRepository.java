package wiki.creeper.harbor.world.housing;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import wiki.creeper.harbor.world.api.VisitPolicy;

/** DB access for plot profiles, bans, visits and the plot browser (V2, proposed). */
final class ProfileRepository {

    private ProfileRepository() {}

    /** One plot in the browser. */
    record BrowseRow(
            long plotId,
            UUID owner,
            String ownerName,
            String name,
            String greeting,
            int likes,
            int visits,
            int size) {}

    /** Browser order. */
    enum Sort {
        LIKES("p.likes DESC, COALESCE(f.visits, 0) DESC"),
        VISITS("COALESCE(f.visits, 0) DESC, p.likes DESC"),
        NEW("p.created_at DESC");

        final String order;

        Sort(String order) {
            this.order = order;
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static PlotProfile load(Connection c, long plotId) throws SQLException {
        PlotProfile profile = PlotProfile.EMPTY;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT name, greeting, time_mode, weather, visits FROM housing_profile WHERE plot_id = ?")) {
            ps.setLong(1, plotId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    profile =
                            new PlotProfile(
                                    rs.getString(1),
                                    rs.getString(2),
                                    PlotProfile.Time.parse(rs.getString(3)),
                                    PlotProfile.Weather.parse(rs.getString(4)),
                                    rs.getInt(5),
                                    Set.of());
                }
            }
        }
        Set<UUID> banned = new HashSet<>();
        try (PreparedStatement ps =
                c.prepareStatement("SELECT uuid FROM housing_ban WHERE plot_id = ?")) {
            ps.setLong(1, plotId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    banned.add(rs.getObject(1, UUID.class));
                }
            }
        }
        return profile.withBanned(banned);
    }

    private static void ensure(Connection c, long plotId) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("INSERT IGNORE INTO housing_profile (plot_id) VALUES (?)")) {
            ps.setLong(1, plotId);
            ps.executeUpdate();
        }
    }

    static void saveText(Connection c, long plotId, String name, String greeting)
            throws SQLException {
        ensure(c, plotId);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_profile SET name = ?, greeting = ? WHERE plot_id = ?")) {
            ps.setString(1, name);
            ps.setString(2, greeting);
            ps.setLong(3, plotId);
            ps.executeUpdate();
        }
    }

    static void saveAmbience(
            Connection c, long plotId, PlotProfile.Time time, PlotProfile.Weather weather)
            throws SQLException {
        ensure(c, plotId);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_profile SET time_mode = ?, weather = ? WHERE plot_id = ?")) {
            ps.setString(1, time.name());
            ps.setString(2, weather.name());
            ps.setLong(3, plotId);
            ps.executeUpdate();
        }
    }

    static void ban(Connection c, long plotId, UUID uuid, boolean add) throws SQLException {
        String sql =
                add
                        ? "INSERT IGNORE INTO housing_ban (plot_id, uuid) VALUES (?, ?)"
                        : "DELETE FROM housing_ban WHERE plot_id = ? AND uuid = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, plotId);
            ps.setObject(2, uuid);
            ps.executeUpdate();
        }
        if (add) {
            // A banned player cannot stay a co-builder
            HousingRepository.member(c, plotId, uuid, false);
        }
    }

    /**
     * Counts a visit once per visitor per plot per day.
     *
     * @return the new visit total, or -1 if this visitor was already counted today
     */
    static int visit(Connection c, long plotId, UUID uuid, LocalDate day) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO housing_visit (plot_id, uuid, day) VALUES (?, ?, ?)")) {
            ps.setLong(1, plotId);
            ps.setObject(2, uuid);
            ps.setObject(3, day);
            if (ps.executeUpdate() == 0) {
                return -1;
            }
        }
        ensure(c, plotId);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_profile SET visits = visits + 1 WHERE plot_id = ?")) {
            ps.setLong(1, plotId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps =
                c.prepareStatement("SELECT visits FROM housing_profile WHERE plot_id = ?")) {
            ps.setLong(1, plotId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Public plots for the browser, best first. */
    static List<BrowseRow> browse(Connection c, Sort sort, int limit) throws SQLException {
        List<BrowseRow> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT p.plot_id, p.owner, COALESCE(pl.name, ''), COALESCE(f.name, ''), "
                                + "COALESCE(f.greeting, ''), p.likes, COALESCE(f.visits, 0), p.size "
                                + "FROM housing_plot p "
                                + "LEFT JOIN players pl ON pl.uuid = p.owner "
                                + "LEFT JOIN housing_profile f ON f.plot_id = p.plot_id "
                                + "WHERE p.visit_policy = ? ORDER BY "
                                + sort.order
                                + " LIMIT ?")) {
            ps.setString(1, VisitPolicy.PUBLIC.name());
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new BrowseRow(
                                    rs.getLong(1),
                                    rs.getObject(2, UUID.class),
                                    rs.getString(3),
                                    rs.getString(4),
                                    rs.getString(5),
                                    rs.getInt(6),
                                    rs.getInt(7),
                                    rs.getInt(8)));
                }
            }
        }
        return out;
    }

    /** Names of the given players (for builder and ban lists). */
    static List<String[]> names(Connection c, Set<UUID> uuids) throws SQLException {
        List<String[]> out = new ArrayList<>();
        for (UUID uuid : uuids) {
            try (PreparedStatement ps =
                    c.prepareStatement("SELECT name FROM players WHERE uuid = ?")) {
                ps.setObject(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    out.add(
                            new String[] {
                                uuid.toString(), rs.next() ? rs.getString(1) : uuid.toString()
                            });
                }
            }
        }
        out.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
        return out;
    }
}
