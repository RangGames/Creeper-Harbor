package wiki.creeper.harbor.fishing.forge;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.PlayerComponent;

final class ForgeStore {
    private ForgeStore() {}

    record Snapshot(long revision, String payload) {}

    static final PlayerComponent<Snapshot> DATA =
            new PlayerComponent<>(
                    "fishing_forge",
                    ForgeStore::load,
                    (c, id, season, state) -> write(c, id, state, false));

    private static Snapshot load(Connection c, UUID id, SeasonId season) throws SQLException {
        try (var ps =
                c.prepareStatement("SELECT revision,payload FROM fishing_forge WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return new Furnace().snapshot(0, season.value());
                var saved = new Snapshot(rs.getLong(1), rs.getString(2));
                return Furnace.read(saved, season.value())
                        .snapshot(saved.revision(), season.value());
            }
        }
    }

    // A queued autosave must never replace a newer ledger commit.
    static void write(Connection c, UUID id, Snapshot next, boolean paid) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO fishing_forge(uuid,revision,payload) VALUES(?,?,?) ON DUPLICATE KEY UPDATE payload=IF(revision<VALUES(revision),VALUES(payload),payload),revision=GREATEST(revision,VALUES(revision))")) {
            ps.setString(1, id.toString());
            ps.setLong(2, next.revision());
            ps.setString(3, next.payload());
            ps.executeUpdate();
        }
        if (paid) {
            try (var ps =
                    c.prepareStatement(
                            "SELECT revision,payload FROM fishing_forge WHERE uuid=? FOR UPDATE")) {
                ps.setString(1, id.toString());
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()
                            || rs.getLong(1) != next.revision()
                            || !next.payload().equals(rs.getString(2)))
                        throw new SQLException("Stale forge revision");
                }
            }
        }
    }
}
