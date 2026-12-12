package wiki.creeper.harbor.mahjong;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.Database;

/** Per-player match records by mode (table mahjong_record). */
final class Records {

    /** One mode's totals. */
    record Line(String mode, int games, int firsts, int rankSum, int best, long scoreSum) {}

    /** A ranked profile; rating in tenths of a point. */
    @SuppressWarnings("ArrayRecordComponent")
    record Rank(UUID id, String name, int rating, int games, int[] places) {
        Rank {
            places = places.clone();
        }

        @Override
        public int[] places() {
            return places.clone();
        }
    }

    private final Database db;
    private final Logger log;

    Records(Database db, Logger log) {
        this.db = db;
        this.log = log;
    }

    /** Adds one finished match (rank 0 = first). */
    void add(UUID id, String mode, int rank, int score) {
        var _ =
                db.asyncVoid(
                                c -> {
                                    try (PreparedStatement ps =
                                            c.prepareStatement(
                                                    "INSERT INTO mahjong_record (uuid, mode, games, firsts,"
                                                            + " rank_sum, best_score, score_sum) VALUES (?,"
                                                            + " ?, 1, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE"
                                                            + " games = games + 1, firsts = firsts +"
                                                            + " VALUES(firsts), rank_sum = rank_sum +"
                                                            + " VALUES(rank_sum), best_score ="
                                                            + " GREATEST(best_score, VALUES(best_score)),"
                                                            + " score_sum = score_sum + VALUES(score_sum)")) {
                                        ps.setObject(1, id);
                                        ps.setString(2, mode);
                                        ps.setInt(3, rank == 0 ? 1 : 0);
                                        ps.setInt(4, rank + 1);
                                        ps.setInt(5, score);
                                        ps.setLong(6, score);
                                        ps.executeUpdate();
                                    }
                                })
                        .exceptionally(
                                e -> {
                                    log.warn("mahjong record save failed: {}", String.valueOf(e));
                                    return null;
                                });
    }

    CompletableFuture<List<Line>> load(UUID id) {
        return db.async(
                c -> {
                    List<Line> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT mode, games, firsts, rank_sum, best_score, score_sum"
                                            + " FROM mahjong_record WHERE uuid = ?")) {
                        ps.setObject(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(
                                        new Line(
                                                rs.getString(1),
                                                rs.getInt(2),
                                                rs.getInt(3),
                                                rs.getInt(4),
                                                rs.getInt(5),
                                                rs.getLong(6)));
                            }
                        }
                    }
                    return out;
                });
    }

    /** Adds a ranked result (place 0..3, delta in tenths); completes with the new rating. */
    CompletableFuture<Integer> addRank(UUID id, String name, int place, int delta) {
        String[] cols = {"firsts", "seconds", "thirds", "fourths"};
        String col = cols[place];
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO mahjong_rank (uuid, name, rating, games, "
                                            + col
                                            + ") VALUES (?, ?, ?, 1, 1) ON DUPLICATE KEY UPDATE"
                                            + " name = VALUES(name), rating = rating +"
                                            + " VALUES(rating), games = games + 1, "
                                            + col
                                            + " = "
                                            + col
                                            + " + 1")) {
                        ps.setObject(1, id);
                        ps.setString(2, name);
                        ps.setInt(3, delta);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement("SELECT rating FROM mahjong_rank WHERE uuid = ?")) {
                        ps.setObject(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : delta;
                        }
                    }
                });
    }

    CompletableFuture<List<Rank>> top(int n) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT uuid, name, rating, games, firsts, seconds, thirds,"
                                            + " fourths FROM mahjong_rank ORDER BY rating DESC,"
                                            + " games DESC LIMIT ?")) {
                        ps.setInt(1, n);
                        return ranks(ps);
                    }
                });
    }

    CompletableFuture<List<Rank>> rank(UUID id) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT uuid, name, rating, games, firsts, seconds, thirds,"
                                            + " fourths FROM mahjong_rank WHERE uuid = ?")) {
                        ps.setObject(1, id);
                        return ranks(ps);
                    }
                });
    }

    private static List<Rank> ranks(PreparedStatement ps) throws java.sql.SQLException {
        List<Rank> out = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(
                        new Rank(
                                rs.getObject(1, UUID.class),
                                rs.getString(2),
                                rs.getInt(3),
                                rs.getInt(4),
                                new int[] {
                                    rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8)
                                }));
            }
        }
        return out;
    }
}
