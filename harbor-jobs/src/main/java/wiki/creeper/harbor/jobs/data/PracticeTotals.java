package wiki.creeper.harbor.jobs.data;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.jobs.api.Practice;

/** Independent columns let normal skill updates and practice saves occur in either order. */
public record PracticeTotals(Map<Practice, Integer> totals) {
    public static final PlayerComponent<PracticeTotals> COMPONENT =
            new PlayerComponent<>("job_practice", PracticeTotals::load, PracticeTotals::save);

    public PracticeTotals {
        totals = Map.copyOf(totals);
    }

    public int units(Practice activity) {
        return totals.getOrDefault(activity, 0);
    }

    public PracticeTotals advance(Practice activity, int amount, int ceiling) {
        int before = units(activity);
        if (amount <= 0 || before >= ceiling) return this;
        var updated = new EnumMap<Practice, Integer>(Practice.class);
        updated.putAll(totals);
        updated.put(activity, before + Math.min(amount, ceiling - before));
        return new PracticeTotals(updated);
    }

    static PracticeTotals load(Connection c, UUID uuid, SeasonId season) throws SQLException {
        try (var query =
                c.prepareStatement(
                        "SELECT rod_catches, sailed_blocks, rare_catches, production_units, fish_sold FROM jobs_state WHERE uuid=? AND season=?")) {
            query.setString(1, uuid.toString());
            query.setInt(2, season.value());
            try (var result = query.executeQuery()) {
                if (!result.next()) return new PracticeTotals(Map.of());
                return new PracticeTotals(
                        Map.of(
                                Practice.ROD,
                                result.getInt(1),
                                Practice.HELM,
                                result.getInt(2),
                                Practice.RARE_CATCH,
                                result.getInt(3),
                                Practice.PRODUCTION,
                                result.getInt(4),
                                Practice.SALE,
                                result.getInt(5)));
            }
        }
    }

    static void save(Connection c, UUID uuid, SeasonId season, PracticeTotals data)
            throws SQLException {
        try (var update =
                c.prepareStatement(
                        """
            INSERT INTO jobs_state (uuid, season, rod_catches, sailed_blocks, rare_catches, production_units, fish_sold)
            VALUES (?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE
            rod_catches=GREATEST(rod_catches,VALUES(rod_catches)),
            sailed_blocks=GREATEST(sailed_blocks,VALUES(sailed_blocks)),
            rare_catches=GREATEST(rare_catches,VALUES(rare_catches)),
            production_units=GREATEST(production_units,VALUES(production_units)),
            fish_sold=GREATEST(fish_sold,VALUES(fish_sold))
            """)) {
            update.setString(1, uuid.toString());
            update.setInt(2, season.value());
            update.setInt(3, data.units(Practice.ROD));
            update.setInt(4, data.units(Practice.HELM));
            update.setInt(5, data.units(Practice.RARE_CATCH));
            update.setInt(6, data.units(Practice.PRODUCTION));
            update.setInt(7, data.units(Practice.SALE));
            update.executeUpdate();
        }
    }
}
