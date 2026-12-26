package wiki.creeper.harbor.core.group;

import java.sql.*;
import java.util.*;
import wiki.creeper.harbor.core.api.PartyService;

/** Bidirectional social blocks must be honored on backends without the Social plugin too. */
public final class GroupContact {
    private GroupContact() {}

    public static boolean allowed(Connection c, UUID first, UUID second) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT 1 FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?) LIMIT 1")) {
            ps.setObject(1, first);
            ps.setObject(2, second);
            ps.setObject(3, second);
            ps.setObject(4, first);
            try (var rows = ps.executeQuery()) {
                return !rows.next();
            }
        }
    }

    public static List<UUID> audience(Connection c, UUID actor, List<UUID> members)
            throws SQLException {
        if (members.size() <= 1
                || members.size() > PartyService.MAX_MEMBERS
                || !members.contains(actor)) return List.of();
        String slots = String.join(",", Collections.nCopies(members.size(), "?"));
        var hidden = new HashSet<UUID>();
        try (var ps =
                c.prepareStatement(
                        "SELECT target FROM social_block WHERE owner=? AND target IN ("
                                + slots
                                + ") UNION ALL SELECT owner FROM social_block WHERE target=? AND owner IN ("
                                + slots
                                + ")")) {
            int n = 1;
            for (int i = 0; i < 2; i++) {
                ps.setObject(n++, actor);
                for (UUID id : members) ps.setObject(n++, id);
            }
            try (var rows = ps.executeQuery()) {
                while (rows.next()) hidden.add(rows.getObject(1, UUID.class));
            }
        }
        return members.stream().filter(id -> !hidden.contains(id)).toList();
    }
}
