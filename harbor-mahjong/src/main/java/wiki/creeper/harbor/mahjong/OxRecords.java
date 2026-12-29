package wiki.creeper.harbor.mahjong;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Run history determines rank. The wallet is a separate, spendable balance. */
final class OxRecords {
    private OxRecords() {}

    record Rank(UUID uuid, String name, int score) {}

    record Stats(int best, long points) {}

    record Board(Stats personal, List<Rank> ranks) {}

    record Settlement(boolean record, long points) {}

    static Stats stats(Connection c, UUID player) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        """
              SELECT COALESCE((SELECT MAX(score) FROM ox_quiz_run WHERE uuid=?),0),
                     COALESCE((SELECT points FROM ox_quiz_wallet WHERE uuid=?),0)
              """)) {
            ps.setObject(1, player);
            ps.setObject(2, player);
            try (var rs = ps.executeQuery()) {
                rs.next();
                return new Stats(rs.getInt(1), rs.getLong(2));
            }
        }
    }

    /** Database.async commits both writes together. A duplicate run ID rolls back the credit. */
    static Settlement save(Connection c, UUID run, UUID player, String name, int score)
            throws SQLException {
        if (score < 0) throw new IllegalArgumentException("Negative OX score");
        // Lock this wallet before reading the previous best, including on simultaneous finishes.
        try (var ps =
                c.prepareStatement(
                        """
              INSERT INTO ox_quiz_wallet(uuid,points) VALUES(?,?)
              ON DUPLICATE KEY UPDATE points=points+VALUES(points)
              """)) {
            ps.setObject(1, player);
            ps.setInt(2, score);
            ps.executeUpdate();
        }
        Stats state = stats(c, player);
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO ox_quiz_run(run_id,uuid,name,score) VALUES(?,?,?,?)")) {
            ps.setObject(1, run);
            ps.setObject(2, player);
            ps.setString(3, name);
            ps.setInt(4, score);
            ps.executeUpdate();
        }
        return new Settlement(score > state.best(), state.points());
    }

    static Board board(Connection c, UUID viewer) throws SQLException {
        var rows = new ArrayList<Rank>();
        try (var ps =
                        c.prepareStatement(
                                """
            SELECT uuid, name, score FROM (
              SELECT uuid, name, score, finished_at, run_id,
                     ROW_NUMBER() OVER (PARTITION BY uuid ORDER BY score DESC, finished_at, run_id) AS pos
              FROM ox_quiz_run WHERE score > 0
            ) AS ranked WHERE pos=1 ORDER BY score DESC, finished_at, run_id LIMIT 10
            """);
                var rs = ps.executeQuery()) {
            while (rs.next())
                rows.add(new Rank(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3)));
        }
        return new Board(stats(c, viewer), List.copyOf(rows));
    }
}
