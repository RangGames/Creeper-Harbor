package wiki.creeper.harbor.world.housing;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** A crew UUID is never the plot owner. Grade four is the current captain. */
final class FleetRights {
    enum Permission {
        PLACE,
        BREAK,
        INSTANT
    }

    record Grant(boolean allowed, long until) {}

    record Member(String name, int grade, long joined, Map<Permission, Grant> grants) {
        boolean captain() {
            return grade == 4;
        }

        boolean allows(Permission key, long now) {
            if (grade < 1) return false;
            if (captain()) return true;
            Grant g = grants.get(key);
            if (g != null && now < g.until()) return g.allowed();
            return key == Permission.PLACE || (key == Permission.BREAK && grade >= 3);
        }

        boolean mayBreak(boolean own, boolean instant, long now) {
            return grade > 0
                    && (own || allows(Permission.BREAK, now))
                    && (!instant || allows(Permission.INSTANT, now));
        }
    }

    static Map<UUID, Member> load(Connection c, UUID fleet) throws SQLException {
        Map<UUID, Member> result = new HashMap<>();
        try (var ps =
                c.prepareStatement(
                        """
        SELECT m.uuid,p.name,m.grade,UNIX_TIMESTAMP(m.joined_at),r.permission,r.allowed,r.until_ms
        FROM social_crew m JOIN social_fleet f ON f.id=m.fleet AND NOT f.closed
        JOIN players p ON p.uuid=m.uuid
        LEFT JOIN housing_build_right r ON r.actor=m.uuid AND r.fleet=m.fleet AND r.joined=UNIX_TIMESTAMP(m.joined_at)
        WHERE m.fleet=? AND m.grade>0
        """)) {
            ps.setObject(1, fleet);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID u = rs.getObject(1, UUID.class);
                    var m = result.get(u);
                    if (m == null) {
                        m =
                                new Member(
                                        rs.getString(2),
                                        rs.getInt(3),
                                        rs.getLong(4),
                                        new EnumMap<>(Permission.class));
                        result.put(u, m);
                    }
                    String perm = rs.getString(5);
                    if (perm != null)
                        m.grants.put(
                                Permission.valueOf(perm),
                                new Grant(rs.getBoolean(6), rs.getLong(7)));
                }
            }
        }
        return Map.copyOf(result);
    }

    static boolean set(
            Connection c,
            UUID fleet,
            UUID captain,
            UUID actor,
            long joined,
            Permission key,
            boolean allowed,
            long until)
            throws SQLException {
        if (captain.equals(actor)) return false;
        try (var ps =
                c.prepareStatement(
                        """
        SELECT m.uuid FROM social_crew m JOIN social_fleet f ON f.id=m.fleet AND NOT f.closed
        WHERE m.fleet=? AND ((m.uuid=? AND m.grade=4) OR
        (m.uuid=? AND m.grade BETWEEN 1 AND 3 AND UNIX_TIMESTAMP(m.joined_at)=?)) FOR UPDATE
        """)) {
            ps.setObject(1, fleet);
            ps.setObject(2, captain);
            ps.setObject(3, actor);
            ps.setLong(4, joined);
            try (var r = ps.executeQuery()) {
                if (!r.next()) return false;
                if (!r.next()) return false;
            }
        }
        try (var ps =
                c.prepareStatement(
                        """
        INSERT INTO housing_build_right(fleet,actor,joined,permission,allowed,until_ms) VALUES(?,?,?,?,?,?)
        ON DUPLICATE KEY UPDATE joined=VALUES(joined),allowed=VALUES(allowed),until_ms=VALUES(until_ms)
        """)) {
            ps.setObject(1, fleet);
            ps.setObject(2, actor);
            ps.setLong(3, joined);
            ps.setString(4, key.name());
            ps.setBoolean(5, allowed);
            ps.setLong(6, until);
            ps.executeUpdate();
        }
        return true;
    }
}
