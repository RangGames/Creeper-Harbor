package wiki.creeper.harbor.social.hud;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.common.db.Database;

/**
 * Dock mates ("동료", proposed): players who share a housing plot with someone, as owner or
 * co-builder (Harbor-World tables housing_plot and housing_member, read only). Read straight from
 * the database so the lobby, which runs without Harbor-World, knows them too. An empty set when the
 * tables are not there.
 */
final class MateStore {

    private static final String QUERY =
            "SELECT m.uuid FROM housing_member m JOIN housing_plot p ON p.plot_id = m.plot_id"
                    + " WHERE p.owner = ?"
                    + " UNION SELECT p.owner FROM housing_member m JOIN housing_plot p"
                    + " ON p.plot_id = m.plot_id WHERE m.uuid = ?"
                    + " UNION SELECT o.uuid FROM housing_member m JOIN housing_member o"
                    + " ON o.plot_id = m.plot_id WHERE m.uuid = ?";

    private final Database db;

    MateStore(Database db) {
        this.db = db;
    }

    CompletableFuture<Set<UUID>> matesOf(UUID player) {
        return db.async(c -> query(c, player)).exceptionally(_ -> Set.of());
    }

    private static Set<UUID> query(Connection c, UUID player) throws SQLException {
        Set<UUID> out = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(QUERY)) {
            for (int i = 1; i <= 3; i++) {
                ps.setObject(i, player);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(UUID.fromString(rs.getString(1)));
                }
            }
        }
        out.remove(player);
        return out;
    }
}
