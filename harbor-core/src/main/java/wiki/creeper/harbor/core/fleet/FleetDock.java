package wiki.creeper.harbor.core.fleet;

import java.sql.*;
import java.util.*;
import wiki.creeper.harbor.core.api.PlotAllocation;

/** Capture the layout on the main thread; membership and plot rights change in one transaction. */
record FleetDock(int cell, int y) {
    long write(
            Connection c, UUID owner, String name, int size, String policy, Map<UUID, Boolean> crew)
            throws SQLException {
        return PlotAllocation.fleet(c, owner, name, size, policy, crew, cell, y);
    }
}
