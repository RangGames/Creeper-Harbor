package wiki.creeper.harbor.social.fortune;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.social.Pair;

/** Fortunes, stamps and matches (tables social_fortune*, proposed). */
public final class FortuneStore {

    /** Stamps, charms and counts of a player. */
    public record Stats(int stamps, int charms, int great, int cleared) {
        static final Stats NONE = new Stats(0, 0, 0, 0);
    }

    /** A match of the day with the other player's id and score. */
    public record Match(UUID other, int score) {}

    private final Database db;

    public FortuneStore(Database db) {
        this.db = db;
    }

    public CompletableFuture<Optional<Fortune>> get(UUID player, LocalDate day) {
        return db.async(c -> get(c, player, day));
    }

    /**
     * Repair only missing targets from old draws. Never reroll other fields or award another stamp.
     */
    CompletableFuture<Optional<Fortune>> reading(
            UUID player, LocalDate day, ContentSnapshot snapshot) {
        return db.async(
                c -> {
                    Optional<Fortune> row = get(c, player, day);
                    if (row.isEmpty() || row.get().fish() != null) return row;
                    List<String> pool =
                            FortuneRoll.target(
                                            snapshot.all(FishDef.TYPE).values(),
                                            Set.of(),
                                            row.get().place(),
                                            player,
                                            day)
                                    .candidates();
                    if (pool.isEmpty()) return row;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_fortune SET fish=? WHERE uuid=? AND day=? AND fish IS NULL")) {
                        ps.setString(
                                1, pool.get(FortuneRoll.random(player, day).nextInt(pool.size())));
                        ps.setObject(2, player);
                        ps.setDate(3, Date.valueOf(day));
                        ps.executeUpdate();
                    }
                    return get(c, player, day);
                });
    }

    private static Optional<Fortune> get(Connection c, UUID player, LocalDate day)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT grade, focus, stars, fish, place, lucky_hour, lucky_number, phrases,"
                                + " mission, progress, cleared, charm_used, bragged, lucky_catches"
                                + " FROM social_fortune WHERE uuid = ? AND day = ?")) {
            ps.setObject(1, player);
            ps.setDate(2, Date.valueOf(day));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                int[] p = phrases(rs.getString(8));
                return Optional.of(
                        new Fortune(
                                day,
                                rs.getString(1),
                                rs.getString(2),
                                Fortune.parseStars(rs.getString(3)),
                                rs.getString(4),
                                rs.getString(5),
                                rs.getInt(6),
                                rs.getInt(7),
                                p[0],
                                p[1],
                                p[2],
                                p[3],
                                rs.getString(9),
                                rs.getInt(10),
                                rs.getBoolean(11),
                                rs.getBoolean(12),
                                rs.getBoolean(13),
                                rs.getInt(14)));
            }
        }
    }

    private static int[] phrases(String raw) {
        int[] out = {0, 0, 0, -1};
        String[] parts = raw.split(",", -1);
        for (int i = 0; i < out.length && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                // keep the default
            }
        }
        return out;
    }

    /**
     * Stores a fresh draw unless one exists (two servers or double clicks), then returns the stored
     * one; {@code fresh} tells whether this call stored it.
     */
    CompletableFuture<Boolean> lastTwoFair(UUID player, LocalDate day) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT grade FROM social_fortune WHERE uuid=? AND day<? ORDER BY day DESC LIMIT 2")) {
                        ps.setObject(1, player);
                        ps.setDate(2, Date.valueOf(day));
                        try (ResultSet rs = ps.executeQuery()) {
                            for (int i = 0; i < 2; i++)
                                if (!rs.next() || !"fair".equals(rs.getString(1))) return false;
                            return true;
                        }
                    }
                });
    }

    public record Drawn(Fortune fortune, boolean fresh, Stats stats) {}

    public CompletableFuture<Drawn> insert(UUID player, Fortune f, int charmEvery) {
        return db.async(
                c -> {
                    int rows;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO social_fortune (uuid, day, grade, focus,"
                                            + " stars, fish, place, lucky_hour, lucky_number,"
                                            + " phrases, mission, charm_used) VALUES (?, ?, ?, ?,"
                                            + " ?, ?, ?, ?, ?, ?, ?, ?)")) {
                        ps.setObject(1, player);
                        ps.setDate(2, Date.valueOf(f.day()));
                        ps.setString(3, f.grade());
                        ps.setString(4, f.focus());
                        ps.setString(5, f.starsText());
                        ps.setString(6, f.fish());
                        ps.setString(7, f.place());
                        ps.setInt(8, f.hour());
                        ps.setInt(9, f.number());
                        ps.setString(
                                10,
                                f.greeting() + "," + f.line() + "," + f.closing() + "," + f.npc());
                        ps.setString(11, f.mission());
                        ps.setBoolean(12, f.charmUsed());
                        rows = ps.executeUpdate();
                    }
                    if (rows == 0) {
                        return new Drawn(
                                get(c, player, f.day()).orElseThrow(), false, stats(c, player));
                    }
                    // Only the winning insert may spend a charm and award a stamp, in this
                    // transaction.
                    Fortune result = f;
                    if (f.grade().equals(FortuneRules.BAD) && useCharm(c, player)) {
                        result = FortuneRoll.charmed(f);
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "UPDATE social_fortune SET grade=?, stars=?, mission=NULL, charm_used=TRUE WHERE uuid=? AND day=?")) {
                            ps.setString(1, result.grade());
                            ps.setString(2, result.starsText());
                            ps.setObject(3, player);
                            ps.setDate(4, Date.valueOf(f.day()));
                            ps.executeUpdate();
                        }
                    }
                    Stats totals =
                            add(
                                    c,
                                    player,
                                    1,
                                    0,
                                    result.grade().equals(FortuneRules.GREAT) ? 1 : 0,
                                    0);
                    if (charmEvery > 0 && totals.stamps() % charmEvery == 0) {
                        totals = add(c, player, 0, 1, 0, 0);
                    }
                    return new Drawn(result, true, totals);
                });
    }

    /**
     * Adds mission progress (only while the mission is open).
     *
     * @return the fortune after the update, if the mission moved
     */
    public CompletableFuture<Optional<Fortune>> progress(
            UUID player, LocalDate day, String mission, int add, int needed) {
        return db.async(
                c -> {
                    int rows;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    // cleared first: MariaDB assigns left to right
                                    "UPDATE social_fortune SET cleared = (LEAST(progress + ?, ?)"
                                            + " >= ?), progress = LEAST(progress + ?, ?) WHERE uuid"
                                            + " = ? AND day = ? AND mission = ? AND grade = 'bad'"
                                            + " AND cleared = FALSE")) {
                        ps.setInt(1, add);
                        ps.setInt(2, needed);
                        ps.setInt(3, needed);
                        ps.setInt(4, add);
                        ps.setInt(5, needed);
                        ps.setObject(6, player);
                        ps.setDate(7, Date.valueOf(day));
                        ps.setString(8, mission);
                        rows = ps.executeUpdate();
                    }
                    return rows == 1 ? get(c, player, day) : Optional.<Fortune>empty();
                });
    }

    /** Marks today's brag; false if already bragged. */
    public CompletableFuture<Boolean> brag(UUID player, LocalDate day) {
        return db.async(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE social_fortune SET bragged = TRUE WHERE uuid = ? AND"
                                            + " day = ? AND bragged = FALSE")) {
                        ps.setObject(1, player);
                        ps.setDate(2, Date.valueOf(day));
                        return ps.executeUpdate() == 1;
                    }
                });
    }

    /** Runs inside the currency transaction, so the daily quota only counts committed grants. */
    static int luckyCatch(Connection c, UUID player, LocalDate day, String fish, int max)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE social_fortune SET lucky_catches=lucky_catches+1 WHERE uuid=? AND day=?"
                                + " AND fish=? AND lucky_catches < ? AND (grade <> 'bad' OR cleared=TRUE)")) {
            ps.setObject(1, player);
            ps.setDate(2, Date.valueOf(day));
            ps.setString(3, fish);
            ps.setInt(4, max);
            if (ps.executeUpdate() != 1)
                throw new LedgerException(LedgerError.REJECTED, "Fortune catch unavailable");
        }
        return get(c, player, day).orElseThrow().luckyCatches();
    }

    // ------------------------------------------------------------------ stats

    public CompletableFuture<Stats> stats(UUID player) {
        return db.async(c -> stats(c, player));
    }

    private static Stats stats(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT stamps, charms, great, cleared FROM social_fortune_stats WHERE"
                                + " uuid = ?")) {
            ps.setObject(1, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4))
                        : Stats.NONE;
            }
        }
    }

    /**
     * Adds to the counters (stamps, charms (may be negative, never below 0), great, cleared).
     *
     * @return the counters after
     */
    public CompletableFuture<Stats> add(
            UUID player, int stamps, int charms, int great, int cleared) {
        return db.async(c -> add(c, player, stamps, charms, great, cleared));
    }

    private static Stats add(
            Connection c, UUID player, int stamps, int charms, int great, int cleared)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO social_fortune_stats (uuid, stamps, charms, great,"
                                + " cleared) VALUES (?, ?, GREATEST(?, 0), ?, ?) ON"
                                + " DUPLICATE KEY UPDATE stamps = stamps + VALUES(stamps),"
                                + " charms = GREATEST(charms + ?, 0), great = great +"
                                + " VALUES(great), cleared = cleared + VALUES(cleared)")) {
            ps.setObject(1, player);
            ps.setInt(2, stamps);
            ps.setInt(3, charms);
            ps.setInt(4, great);
            ps.setInt(5, cleared);
            ps.setInt(6, charms);
            ps.executeUpdate();
        }
        return stats(c, player);
    }

    private static boolean useCharm(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE social_fortune_stats SET charms = charms - 1 WHERE uuid"
                                + " = ? AND charms > 0")) {
            ps.setObject(1, player);
            return ps.executeUpdate() == 1;
        }
    }

    // ------------------------------------------------------------------ matches

    public CompletableFuture<Void> match(LocalDate day, UUID x, UUID y, int score) {
        Pair pair = Pair.of(x, y);
        return db.asyncVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO social_fortune_match (day, a, b, score) VALUES (?,"
                                            + " ?, ?, ?) ON DUPLICATE KEY UPDATE score ="
                                            + " VALUES(score)")) {
                        ps.setDate(1, Date.valueOf(day));
                        ps.setObject(2, pair.a());
                        ps.setObject(3, pair.b());
                        ps.setInt(4, score);
                        ps.executeUpdate();
                    }
                });
    }

    /** Matches of the day of a player with at least {@code minScore}. */
    public CompletableFuture<List<Match>> matches(UUID player, LocalDate day, int minScore) {
        return db.async(
                c -> {
                    List<Match> out = new ArrayList<>();
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT IF(a = ?, b, a), score FROM social_fortune_match WHERE"
                                            + " day = ? AND (a = ? OR b = ?) AND score >= ?")) {
                        ps.setObject(1, player);
                        ps.setDate(2, Date.valueOf(day));
                        ps.setObject(3, player);
                        ps.setObject(4, player);
                        ps.setInt(5, minScore);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(new Match(UUID.fromString(rs.getString(1)), rs.getInt(2)));
                            }
                        }
                    }
                    return out;
                });
    }
}
