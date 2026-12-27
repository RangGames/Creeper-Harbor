package wiki.creeper.harbor.world.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Collection's transaction hook for removing exhibits when a plot is reset or transferred. */
@FunctionalInterface
public interface PlotDisplays {
    void clear(Connection c, long plotId) throws SQLException;

    /** Run before editing an exhibit. Serialize with plot resets, transfers and tank removal. */
    static void requireSlot(Connection c, long plotId, UUID owner, int slot) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT p.plot_id FROM housing_plot p INNER JOIN housing_anchor a ON p.plot_id=a.plot_id "
                                + "WHERE p.plot_id=? AND p.owner=? AND a.slot=? FOR UPDATE")) {
            ps.setLong(1, plotId);
            ps.setObject(2, owner);
            ps.setInt(3, slot);
            try (var rows = ps.executeQuery()) {
                if (!rows.next())
                    throw new SQLException("The display no longer belongs to this dock");
            }
        }
    }
}
