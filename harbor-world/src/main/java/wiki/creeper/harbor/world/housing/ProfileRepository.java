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
            int size,
            int weekly,
            DockProgress progress) {}

    /** Browser order. */
    enum Sort {
        WEEK("COALESCE(w.likes, 0) DESC, p.likes DESC"),
        LIKES("p.likes DESC, COALESCE(f.visits, 0) DESC"),
        VISITS("COALESCE(f.visits, 0) DESC, p.likes DESC"),
        NEW("p.created_at DESC"),
        LEVEL("p.likes DESC, COALESCE(f.visits, 0) DESC"),
        TEAM("m.added_at DESC"),
        RECENT("history.last_day DESC"),
        LIKED("history.last_day DESC");

        final String order;

        Sort(String order) {
            this.order = order;
        }

        static Sort parse(String sort) {
            return switch (sort) {
                case "방문" -> VISITS;
                case "성장" -> LEVEL;
                case "협업" -> TEAM;
                case "최근" -> RECENT;
                case "추천" -> LIKED;
                case "주간" -> WEEK;
                case "새" -> NEW;
                default -> LIKES;
            };
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static PlotProfile load(Connection c, long plotId) throws SQLException {
        PlotProfile profile = PlotProfile.EMPTY;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT name, greeting, time_mode, weather, visits, visitor_flags FROM housing_profile WHERE plot_id = ?")) {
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
                                    Set.of(),
                                    rs.getInt(6));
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

    static void saveFlags(Connection c, long plotId, int flags) throws SQLException {
        ensure(c, plotId);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_profile SET visitor_flags = ? WHERE plot_id = ?")) {
            ps.setInt(1, flags);
            ps.setLong(2, plotId);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ guestbook

    enum Submission {
        WRITTEN,
        DUPLICATE,
        CLOSED
    }

    /**
     * Lock and recheck the current owner, policy and membership even before a remote cache
     * notification arrives.
     */
    static Submission submit(
            Connection c,
            long plotId,
            UUID owner,
            UUID uuid,
            String name,
            String message,
            LocalDate day,
            boolean bypass)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT p.visit_policy, m.uuid IS NOT NULL, b.uuid IS NOT NULL FROM housing_plot p "
                                + "LEFT JOIN housing_member m ON m.plot_id=p.plot_id AND m.uuid=? "
                                + "LEFT JOIN housing_ban b ON b.plot_id=p.plot_id AND b.uuid=? "
                                + "WHERE p.plot_id=? AND p.owner=? AND p.theme<>'default' FOR UPDATE")) {
            ps.setObject(1, uuid);
            ps.setObject(2, uuid);
            ps.setLong(3, plotId);
            ps.setObject(4, owner);
            try (var row = ps.executeQuery()) {
                if (!row.next() || uuid.equals(owner)) return Submission.CLOSED;
                if (!bypass
                        && (row.getBoolean(3)
                                || !("PUBLIC".equals(row.getString(1))
                                        || ("MEMBERS".equals(row.getString(1))
                                                && row.getBoolean(2))))) return Submission.CLOSED;
            }
        }
        return write(c, plotId, uuid, name, message, day)
                ? Submission.WRITTEN
                : Submission.DUPLICATE;
    }

    /** One guestbook entry. */
    record GuestEntry(long id, UUID author, String name, String message, LocalDate day) {}

    /**
     * Writes a guestbook entry (once per visitor per plot per day).
     *
     * @return false if this visitor already wrote today
     */
    static boolean write(
            Connection c, long plotId, UUID uuid, String name, String message, LocalDate day)
            throws SQLException {
        if (message.isBlank()) return false;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO housing_guestbook (plot_id, uuid, name, message, day) "
                                + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, plotId);
            ps.setObject(2, uuid);
            ps.setString(3, name);
            ps.setString(4, message);
            ps.setObject(5, day);
            return ps.executeUpdate() > 0;
        }
    }

    /** Newest entries first. */
    static List<GuestEntry> guestbook(Connection c, long plotId, int limit) throws SQLException {
        List<GuestEntry> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT entry_id, uuid, name, message, day FROM housing_guestbook "
                                + "WHERE plot_id = ? AND message <> '' ORDER BY entry_id DESC LIMIT ?")) {
            ps.setLong(1, plotId);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(
                            new GuestEntry(
                                    rs.getLong(1),
                                    rs.getObject(2, UUID.class),
                                    rs.getString(3),
                                    rs.getString(4),
                                    rs.getObject(5, LocalDate.class)));
                }
            }
        }
        return out;
    }

    // Keep the unique (plot, author, day) key. Blank text is never a valid guestbook entry.
    static void deleteEntry(Connection c, long plotId, long entryId) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_guestbook SET name='', message='' WHERE plot_id = ? AND entry_id = ?")) {
            ps.setLong(1, plotId);
            ps.setLong(2, entryId);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ directory

    /** Directory line for plot nameplates: every plot, lightweight. */
    record PlateRow(
            long plotId,
            int gridX,
            int gridZ,
            int size,
            String ownerName,
            String name,
            int likes,
            int visits,
            VisitPolicy policy,
            String greeting,
            int tanks) {}

    static List<PlateRow> plates(Connection c) throws SQLException {
        List<PlateRow> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT p.plot_id, p.grid_x, p.grid_z, p.size, COALESCE(pl.name, ''), "
                                + "COALESCE(f.name, ''), p.likes, COALESCE(f.visits, 0), p.visit_policy, COALESCE(f.greeting, ''), (SELECT COUNT(*) FROM housing_anchor a WHERE a.plot_id = p.plot_id) "
                                + "FROM housing_plot p LEFT JOIN players pl ON pl.uuid = p.owner "
                                + "LEFT JOIN housing_profile f ON f.plot_id = p.plot_id WHERE p.theme <> 'default'")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    VisitPolicy policy;
                    try {
                        policy = VisitPolicy.valueOf(rs.getString(9));
                    } catch (IllegalArgumentException e) {
                        policy = VisitPolicy.PUBLIC;
                    }
                    out.add(
                            new PlateRow(
                                    rs.getLong(1),
                                    rs.getInt(2),
                                    rs.getInt(3),
                                    rs.getInt(4),
                                    rs.getString(5),
                                    rs.getString(6),
                                    rs.getInt(7),
                                    rs.getInt(8),
                                    policy,
                                    rs.getString(10),
                                    rs.getInt(11)));
                }
            }
        }
        return out;
    }

    /** Grows the plot if it still has the expected size (paid expansion, same transaction). */
    static void expand(Connection c, long plotId, int from, int to) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE housing_plot SET size = ? WHERE plot_id = ? AND size = ?")) {
            ps.setInt(1, to);
            ps.setLong(2, plotId);
            ps.setInt(3, from);
            if (ps.executeUpdate() == 0) {
                throw new wiki.creeper.harbor.common.ledger.LedgerException(
                        wiki.creeper.harbor.common.ledger.LedgerError.REJECTED,
                        "plot size changed");
            }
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

    /** Personal lists only include plots the viewer may still enter. */
    static List<BrowseRow> browse(
            Connection c,
            Sort sort,
            int limit,
            LocalDate weekStart,
            UUID viewer,
            wiki.creeper.harbor.world.content.WorldBalance balance)
            throws SQLException {
        return browse(c, sort, limit, weekStart, viewer, balance, "");
    }

    static List<BrowseRow> browse(
            Connection c,
            Sort sort,
            int limit,
            LocalDate weekStart,
            UUID viewer,
            wiki.creeper.harbor.world.content.WorldBalance balance,
            String query)
            throws SQLException {
        String term = query.strip().replace(" ", "");
        String history =
                switch (sort) {
                    case RECENT -> "housing_visit";
                    case LIKED -> "housing_like";
                    default -> "";
                };
        String join =
                history.isEmpty()
                        ? ""
                        : " JOIN (SELECT plot_id, MAX(day) last_day FROM "
                                + history
                                + " WHERE uuid = ? GROUP BY plot_id) history ON history.plot_id = p.plot_id ";
        String filter =
                switch (sort) {
                    case TEAM -> "m.uuid IS NOT NULL AND p.visit_policy IN ('PUBLIC','MEMBERS')";
                    case RECENT, LIKED ->
                            "(p.visit_policy = 'PUBLIC' OR (p.visit_policy = 'MEMBERS' AND m.uuid IS NOT NULL))";
                    default -> "p.visit_policy = 'PUBLIC'";
                };
        List<BrowseRow> out = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT p.plot_id, p.owner, COALESCE(pl.name, ''), COALESCE(f.name, ''), "
                                + "COALESCE(f.greeting, ''), p.likes, COALESCE(f.visits, 0), p.size, COALESCE(w.likes, 0), "
                                + "(SELECT COUNT(*) FROM housing_anchor a WHERE a.plot_id = p.plot_id) "
                                + "FROM housing_plot p LEFT JOIN players pl ON pl.uuid = p.owner "
                                + "LEFT JOIN housing_profile f ON f.plot_id = p.plot_id "
                                + "LEFT JOIN (SELECT plot_id, COUNT(*) likes FROM housing_like "
                                + "WHERE day >= ? GROUP BY plot_id) w ON w.plot_id = p.plot_id "
                                + "LEFT JOIN housing_member m ON m.plot_id = p.plot_id AND m.uuid = ? "
                                + "LEFT JOIN housing_ban b ON b.plot_id = p.plot_id AND b.uuid = ? "
                                + join
                                + "WHERE p.theme <> 'default' AND b.uuid IS NULL AND "
                                + filter
                                + (term.isEmpty()
                                        ? ""
                                        : " AND (LOCATE(LOWER(?),LOWER(pl.name))>0 OR LOCATE(LOWER(?),LOWER(REPLACE(f.name,' ','')))>0)")
                                + " ORDER BY "
                                + sort.order
                                + ", p.plot_id"
                                + (sort == Sort.LEVEL ? "" : " LIMIT ?"))) {
            ps.setObject(1, weekStart);
            ps.setObject(2, viewer);
            ps.setObject(3, viewer);
            int index = 4;
            if (!history.isEmpty()) {
                ps.setObject(index++, viewer);
            }
            if (!term.isEmpty()) {
                ps.setString(index++, term);
                ps.setString(index++, term);
            }
            if (sort != Sort.LEVEL) {
                ps.setInt(index, limit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString(4);
                    String greeting = rs.getString(5);
                    int likes = rs.getInt(6);
                    int visits = rs.getInt(7);
                    int size = rs.getInt(8);
                    out.add(
                            new BrowseRow(
                                    rs.getLong(1),
                                    rs.getObject(2, UUID.class),
                                    rs.getString(3),
                                    name,
                                    greeting,
                                    likes,
                                    visits,
                                    size,
                                    rs.getInt(9),
                                    progress(
                                            balance,
                                            name,
                                            greeting,
                                            rs.getInt(10),
                                            size,
                                            visits,
                                            likes)));
                }
            }
        }
        if (sort == Sort.LEVEL) {
            out.sort(
                    java.util.Comparator.comparingInt((BrowseRow row) -> row.progress().level())
                            .reversed());
        }
        return List.copyOf(out.subList(0, Math.min(limit, out.size())));
    }

    static DockProgress progress(
            wiki.creeper.harbor.world.content.WorldBalance balance,
            String name,
            String greeting,
            int tanks,
            int size,
            int visits,
            int likes) {
        return DockProgress.of(
                name,
                greeting,
                tanks,
                size,
                visits,
                likes,
                balance.housingLargeSize(),
                balance.b().integer("world.housing.goal_visits", 10),
                balance.b().integer("world.housing.goal_likes", 5));
    }

    record Daily(LocalDate day, int visits, int likes, int notes) {}

    /** Seven game days including today. Only aggregate counts are returned to the owner. */
    static List<Daily> activity(Connection c, UUID owner, LocalDate today) throws SQLException {
        List<Daily> days = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT day, SUM(visits), SUM(activity.likes), SUM(notes) FROM ("
                                + "SELECT plot_id, day, 1 visits, 0 likes, 0 notes FROM housing_visit WHERE day >= ? "
                                + "UNION ALL SELECT plot_id, day, 0, 1, 0 FROM housing_like WHERE day >= ? "
                                + "UNION ALL SELECT plot_id, day, 0, 0, 1 FROM housing_guestbook WHERE day >= ? AND message <> '' "
                                + ") activity JOIN housing_plot p ON p.plot_id = activity.plot_id WHERE p.owner = ? GROUP BY day ORDER BY day DESC")) {
            for (int i = 1; i <= 3; i++) {
                ps.setObject(i, today.minusDays(6));
            }
            ps.setObject(4, owner);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    days.add(
                            new Daily(
                                    rs.getDate(1).toLocalDate(),
                                    rs.getInt(2),
                                    rs.getInt(3),
                                    rs.getInt(4)));
                }
            }
        }
        return days;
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
