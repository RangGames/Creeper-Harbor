package wiki.creeper.harbor.mahjong;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.common.db.SqlConsumer;

/** Executed in a single Database.async transaction together with the coin mail. */
final class OxRecords {
    private OxRecords() {}

    record Rank(String name, int score) {}

    static int best(Connection c, UUID player) throws SQLException {
        try (var ps =
                c.prepareStatement("SELECT COALESCE(MAX(score),0) FROM ox_quiz_run WHERE uuid=?")) {
            ps.setObject(1, player);
            try (var rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    static boolean save(
            Connection c, UUID run, UUID player, String name, int score, List<SqlConsumer> rewards)
            throws SQLException {
        int previous = best(c, player);
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO ox_quiz_run(run_id,uuid,name,score) VALUES(?,?,?,?)")) {
            ps.setObject(1, run);
            ps.setObject(2, player);
            ps.setString(3, name);
            ps.setInt(4, score);
            ps.executeUpdate();
        }
        for (var reward : rewards) reward.accept(c);
        return score > previous;
    }

    static List<Rank> top(Connection c) throws SQLException {
        var rows = new ArrayList<Rank>();
        try (var ps =
                        c.prepareStatement(
                                """
            SELECT name, score FROM (
              SELECT name, score, finished_at, run_id,
                     ROW_NUMBER() OVER (PARTITION BY uuid ORDER BY score DESC, finished_at, run_id) AS pos
              FROM ox_quiz_run WHERE score > 0
            ) AS ranked WHERE pos=1 ORDER BY score DESC, finished_at, run_id LIMIT 10
            """);
                var rs = ps.executeQuery()) {
            while (rs.next()) rows.add(new Rank(rs.getString(1), rs.getInt(2)));
        }
        return rows;
    }
}
