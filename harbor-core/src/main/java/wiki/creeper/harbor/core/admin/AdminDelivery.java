package wiki.creeper.harbor.core.admin;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;

record AdminDelivery(
        long id, UUID target, String actor, String origin, String route, String arguments) {
    static @Nullable PlayerRef find(Connection c, String name) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT uuid,name FROM players WHERE name=? ORDER BY last_join DESC LIMIT 2")) {
            q.setString(1, name);
            try (var rs = q.executeQuery()) {
                if (!rs.next()) return null;
                var ref = new PlayerRef(UUID.fromString(rs.getString(1)), rs.getString(2));
                return rs.next() ? null : ref;
            }
        }
    }

    void enqueue(Connection c, int season) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO admin_delivery(season,target,actor,origin,route,arguments) VALUES(?,?,?,?,?,?)")) {
            q.setInt(1, season);
            q.setString(2, target.toString());
            q.setString(3, actor);
            q.setString(4, origin);
            q.setString(5, route);
            q.setString(6, arguments);
            q.executeUpdate();
        }
    }

    // Only fetch the oldest outstanding command per player and route, so unavailable modules cannot
    // block others. Never replay an ambiguous dispatch.
    static List<AdminDelivery> pending(Connection c, int season, List<UUID> ids)
            throws SQLException {
        if (ids.isEmpty()) return List.of();
        List<AdminDelivery> rows = new ArrayList<>();
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        try (var q =
                c.prepareStatement(
                        "SELECT id,target,actor,origin,route,arguments FROM admin_delivery WHERE id IN (SELECT MIN(id) FROM admin_delivery WHERE season=? AND target IN ("
                                + marks
                                + ") AND state='pending' GROUP BY target,route) ORDER BY id")) {
            q.setInt(1, season);
            for (int i = 0; i < ids.size(); i++) q.setString(i + 2, ids.get(i).toString());
            try (var rs = q.executeQuery()) {
                while (rs.next())
                    rows.add(
                            new AdminDelivery(
                                    rs.getLong(1),
                                    UUID.fromString(rs.getString(2)),
                                    rs.getString(3),
                                    rs.getString(4),
                                    rs.getString(5),
                                    rs.getString(6)));
            }
        }
        return rows;
    }

    boolean transition(Connection c, String from, String to) throws SQLException {
        try (var q =
                c.prepareStatement("UPDATE admin_delivery SET state=? WHERE id=? AND state=?")) {
            q.setString(1, to);
            q.setLong(2, id);
            q.setString(3, from);
            return q.executeUpdate() == 1;
        }
    }
}
