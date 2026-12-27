package wiki.creeper.harbor.core.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;

/** Read-only fleet records for the shared dock. Run on a database worker. */
public final class FleetAquarium {
    private FleetAquarium() {}

    public record Specimen(double size, Instant recordedAt) {}

    /** Empty optional for personal owners. An empty fleet has no personal fallback. */
    public static Optional<Map<FishId, Specimen>> catches(Connection c, UUID owner)
            throws SQLException {
        try (var statement =
                c.prepareStatement(
                        "SELECT t.species,t.cm,t.caught_at FROM social_fleet f LEFT JOIN social_fleet_tank t"
                                + " ON f.id=t.fleet AND f.closed=FALSE WHERE f.id=?")) {
            statement.setObject(1, owner);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                Map<FishId, Specimen> result = new HashMap<>();
                do {
                    String species = rows.getString(1);
                    if (species == null) continue;
                    var id = HarborId.tryParse(species).filter(k -> k.path().startsWith("fish/"));
                    if (id.isEmpty()) continue;
                    result.put(
                            new FishId(id.get()),
                            new Specimen(rows.getDouble(2), rows.getTimestamp(3).toInstant()));
                } while (rows.next());
                return Optional.of(Map.copyOf(result));
            }
        }
    }
}
