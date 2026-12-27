package wiki.creeper.harbor.world.housing;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.api.PlotDisplays;

/** One transaction for the plot, its display references and any deferred world cleanup. */
final class PlotAdmin {
    private PlotAdmin() {}

    static Optional<Long> run(
            Connection c, UUID from, @Nullable UUID to, @Nullable PlotDisplays displays)
            throws SQLException {
        long id;
        try (var ps =
                c.prepareStatement("SELECT plot_id FROM housing_plot WHERE owner=? FOR UPDATE")) {
            ps.setObject(1, from);
            try (var rows = ps.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                id = rows.getLong(1);
            }
        }
        if (to != null && HousingRepository.byOwner(c, to).isPresent()) return Optional.empty();
        if (displays != null) {
            displays.clear(c, id);
        } else {
            // A disabled Collection module must not leave another owner's exhibits behind.
            try (var tables =
                    c.getMetaData().getTables(c.getCatalog(), null, "housing_display", null)) {
                if (tables.next())
                    throw new SQLException("Dock exhibit cleanup service unavailable");
            }
        }
        if (to == null) {
            TankCleanup.enqueue(c, id);
            HousingRepository.reset(c, id);
        } else {
            HousingRepository.transfer(c, id, to);
        }
        return Optional.of(id);
    }
}
