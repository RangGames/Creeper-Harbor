package wiki.creeper.harbor.core.api;

import java.sql.*;
import java.util.Map;
import java.util.UUID;

/** One allocation rule for world plots and fleet transactions on non-World servers. */
public final class PlotAllocation {
    private PlotAllocation() {}

    public record Cell(int x, int z) {}

    /** The n-th cell (0 = origin, then a counter-clockwise spiral starting to the right). */
    public static Cell cell(long n) {
        if (n < 0) {
            throw new IllegalArgumentException("플롯 번호는 0 이상입니다: " + n);
        }
        if (n == 0) {
            return new Cell(0, 0);
        }
        // Ring k: 8k cells, starting index (2k-1)^2
        long k = (long) Math.ceil((Math.sqrt((double) (n + 1)) - 1) / 2);
        long side = 2 * k;
        long start = (2 * k - 1) * (2 * k - 1);
        long t = n - start;
        long x;
        long z;
        if (t < side) { // Right side, bottom to top
            x = k;
            z = -k + 1 + t;
        } else if (t < 2 * side) { // Top side, right to left
            x = k - 1 - (t - side);
            z = k;
        } else if (t < 3 * side) { // Left side, top to bottom
            x = -k;
            z = k - 1 - (t - 2 * side);
        } else { // Bottom side, left to right
            x = -k + 1 + (t - 3 * side);
            z = -k;
        }
        return new Cell((int) x, (int) z);
    }

    /**
     * New plot: inserts at the next spiral index. On a collision with another server (unique
     * violation), bumps the index and retries.
     *
     * @param spawn function returning (block x, y, z, yaw) (cell index → entry point)
     */
    public static long create(
            Connection c, UUID owner, int size, java.util.function.LongFunction<double[]> spawn)
            throws SQLException {
        long next;
        try (PreparedStatement ps =
                c.prepareStatement("SELECT COALESCE(MAX(plot_id) + 1, 0) FROM housing_plot")) {
            try (ResultSet rs = ps.executeQuery()) {
                next = rs.next() ? rs.getLong(1) : 0;
            }
        }
        for (int attempt = 0; attempt < 8; attempt++, next++) {
            Cell cell = cell(next);
            double[] s = spawn.apply(next);
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "INSERT IGNORE INTO housing_plot (plot_id, owner, size, grid_x, grid_z, spawn_x, spawn_y, spawn_z, spawn_yaw) "
                                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, next);
                ps.setObject(2, owner);
                ps.setInt(3, size);
                ps.setInt(4, cell.x());
                ps.setInt(5, cell.z());
                ps.setDouble(6, s[0]);
                ps.setDouble(7, s[1]);
                ps.setDouble(8, s[2]);
                ps.setFloat(9, (float) s[3]);
                if (ps.executeUpdate() > 0) {
                    return next;
                }
            }
            // The ignored insert holds a shared duplicate-key lock. Read the current owner
            // without upgrading it to an exclusive lock against other simultaneous requests.
            try (var existing =
                    c.prepareStatement(
                            "SELECT plot_id FROM housing_plot WHERE owner=? LOCK IN SHARE MODE")) {
                existing.setObject(1, owner);
                try (var row = existing.executeQuery()) {
                    if (row.next()) return row.getLong(1);
                }
            }
        }
        // A burst of first visits can outrun the snapshot's MAX(plot_id). The existing
        // transaction retry obtains a fresh snapshot and also rolls back any fleet setup.
        throw new SQLTransactionRollbackException("부두 번호가 동시에 배정되었습니다", "40001");
    }

    public static long fleet(
            Connection c,
            UUID owner,
            String name,
            int size,
            String policy,
            Map<UUID, Boolean> crew,
            int cell,
            int y)
            throws SQLException {
        if (size > cell - 2 || size < 32) throw new java.sql.SQLException("Fleet cell size");
        long id;
        try (var check =
                c.prepareStatement("SELECT plot_id FROM housing_plot WHERE owner=? FOR UPDATE")) {
            check.setObject(1, owner);
            try (var row = check.executeQuery()) {
                id = row.next() ? row.getLong(1) : -1;
            }
        }
        if (id < 0)
            id =
                    create(
                            c,
                            owner,
                            size,
                            n -> {
                                var coords = cell(n);
                                double offset = Math.floorDiv(cell - size, 2) + size / 2.0;
                                return new double[] {
                                    (double) coords.x() * cell + offset + 0.5,
                                    y,
                                    (double) coords.z() * cell + offset + 12.5,
                                    180
                                };
                            });
        try (var ps =
                c.prepareStatement(
                        "UPDATE housing_plot SET theme='fisher', size=GREATEST(size,?) WHERE plot_id=? AND owner=? AND theme IN ('default','fisher')")) {
            ps.setInt(1, size);
            ps.setLong(2, id);
            ps.setObject(3, owner);
            ps.executeUpdate();
        }
        try (var statement =
                c.prepareStatement("UPDATE housing_plot SET visit_policy=? WHERE plot_id=?")) {
            statement.setString(1, policy);
            statement.setLong(2, id);
            statement.executeUpdate();
        }
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO housing_profile(plot_id,name) VALUES (?,?) ON DUPLICATE KEY UPDATE name=VALUES(name)")) {
            ps.setLong(1, id);
            ps.setString(2, name + " 선단 부두");
            ps.executeUpdate();
        }
        try (var ps = c.prepareStatement("DELETE FROM housing_member WHERE plot_id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
        try (var ps =
                c.prepareStatement("INSERT INTO housing_member(plot_id,uuid,role) VALUES(?,?,?)")) {
            for (var entry : crew.entrySet()) {
                ps.setLong(1, id);
                ps.setObject(2, entry.getKey());
                ps.setString(3, entry.getValue() ? "CREW" : "GUEST");
                ps.addBatch();
            }
            ps.executeBatch();
        }
        return id;
    }
}
