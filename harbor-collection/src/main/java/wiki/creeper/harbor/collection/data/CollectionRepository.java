package wiki.creeper.harbor.collection.data;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.SeasonId;

/** Collection SQL. The caller opens the transaction. */
public final class CollectionRepository {

    /** One record row (name via players join). */
    public record RecordRow(
            FishId fish, String league, UUID player, String name, double size, Instant caughtAt) {}

    /** Aquarium state. */
    public record AquariumState(long points, int speciesCount, int stage) {
        public static final AquariumState EMPTY = new AquariumState(0, 0, 0);
    }

    /**
     * One species donated this season (tank display and name tags). donor is the first donor's
     * name.
     */
    public record SpeciesRow(FishId fish, UUID firstDonor, String donor, Instant donatedAt) {}

    private CollectionRepository() {}

    // ------------------------------------------------------------------ collection

    public static CollectionData load(Connection c, UUID uuid, SeasonId season)
            throws SQLException {
        Map<FishId, CollectionEntry> total =
                entries(
                        c,
                        "SELECT fish_id, first_caught, max_size, best_quality, catch_count"
                                + " FROM codex_total WHERE uuid = ?",
                        uuid,
                        null);
        Map<FishId, CollectionEntry> seasonal =
                entries(
                        c,
                        "SELECT fish_id, first_caught, max_size, best_quality, catch_count"
                                + " FROM codex_season WHERE uuid = ? AND season = ?",
                        uuid,
                        season);
        Map<FishId, Integer> hints = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement("SELECT fish_id, level FROM codex_hint WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int level = rs.getInt(2);
                    parse(rs.getString(1)).ifPresent(f -> hints.put(f, level));
                }
            }
        }
        return new CollectionData(total, seasonal, hints, donationCounts(c, uuid, season, false));
    }

    public static Map<FishId, Integer> donationCounts(
            Connection c, UUID uuid, SeasonId season, boolean lock) throws SQLException {
        Map<FishId, Integer> donations = new HashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT fish_id, COUNT(*) FROM aquarium_donation WHERE season = ? AND uuid = ? GROUP BY fish_id"
                                + (lock ? " FOR UPDATE" : ""))) {
            ps.setInt(1, season.value());
            ps.setString(2, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int count = rs.getInt(2);
                    parse(rs.getString(1)).ifPresent(f -> donations.put(f, count));
                }
            }
        }
        return donations;
    }

    /**
     * Stored collection cells of one scope for any player, online or not (read-only, for external
     * readers). season is used for the SEASON scope.
     */
    public static Map<FishId, CollectionEntry> stored(
            Connection c, UUID uuid, CollectionScope scope, SeasonId season) throws SQLException {
        return scope == CollectionScope.TOTAL
                ? entries(
                        c,
                        "SELECT fish_id, first_caught, max_size, best_quality, catch_count"
                                + " FROM codex_total WHERE uuid = ?",
                        uuid,
                        null)
                : entries(
                        c,
                        "SELECT fish_id, first_caught, max_size, best_quality, catch_count"
                                + " FROM codex_season WHERE uuid = ? AND season = ?",
                        uuid,
                        season);
    }

    private static Map<FishId, CollectionEntry> entries(
            Connection c, String sql, UUID uuid, @Nullable SeasonId season) throws SQLException {
        Map<FishId, CollectionEntry> result = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            if (season != null) {
                ps.setInt(2, season.value());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    CollectionEntry entry =
                            new CollectionEntry(
                                    rs.getTimestamp(2).toInstant(),
                                    rs.getBigDecimal(3).doubleValue(),
                                    rs.getInt(4),
                                    rs.getInt(5));
                    parse(rs.getString(1)).ifPresent(f -> result.put(f, entry));
                }
            }
        }
        return result;
    }

    /**
     * Collection upsert (write-behind). Player data is written only by the one server holding the
     * session lock, so the catch count uses the in-memory value as-is.
     */
    public static void upsertCollection(
            Connection c, UUID uuid, @Nullable SeasonId season, FishId fish, CollectionEntry e)
            throws SQLException {
        String table =
                season == null
                        ? "codex_total (uuid, fish_id,"
                        : "codex_season (uuid, season, fish_id,";
        String values = season == null ? "?, ?," : "?, ?, ?,";
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO "
                                + table
                                + " first_caught, max_size, best_quality, catch_count) VALUES ("
                                + values
                                + " ?, ?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE first_caught = LEAST(first_caught, VALUES(first_caught)),"
                                + " max_size = GREATEST(max_size, VALUES(max_size)),"
                                + " best_quality = GREATEST(best_quality, VALUES(best_quality)), catch_count = VALUES(catch_count)")) {
            int i = 1;
            ps.setString(i++, uuid.toString());
            if (season != null) {
                ps.setInt(i++, season.value());
            }
            ps.setString(i++, fish.toString());
            ps.setTimestamp(i++, Timestamp.from(e.firstCaught()));
            ps.setBigDecimal(i++, size(e.maxSize()));
            ps.setInt(i++, e.bestQuality());
            ps.setInt(i, e.count());
            ps.executeUpdate();
        }
    }

    public static void deleteCollection(Connection c, UUID uuid, SeasonId season, FishId fish)
            throws SQLException {
        for (String sql :
                List.of(
                        "DELETE FROM codex_total WHERE uuid = ? AND fish_id = ?",
                        "DELETE FROM codex_season WHERE uuid = ? AND fish_id = ? AND season = ?")) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, fish.toString());
                if (sql.contains("season = ?")) {
                    ps.setInt(3, season.value());
                }
                ps.executeUpdate();
            }
        }
    }

    public static void upsertHint(Connection c, UUID uuid, FishId fish, int level, String source)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO codex_hint (uuid, fish_id, level, source) VALUES (?, ?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE level = GREATEST(level, VALUES(level)), source = VALUES(source),"
                                + " updated_at = CURRENT_TIMESTAMP(3)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, fish.toString());
            ps.setInt(3, level);
            ps.setString(4, source);
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ records

    /**
     * Personal best upsert. Changes caught_at only when the size grows (mind the UPDATE order:
     * caught_at first).
     */
    public static void upsertRecord(
            Connection c,
            FishId fish,
            SeasonId season,
            String league,
            UUID uuid,
            double size,
            Instant at)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO records (fish_id, season, league, uuid, size, caught_at) VALUES (?, ?, ?, ?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE caught_at = IF(VALUES(size) > size, VALUES(caught_at), caught_at),"
                                + " size = GREATEST(size, VALUES(size))")) {
            ps.setString(1, fish.toString());
            ps.setInt(2, season.value());
            ps.setString(3, league);
            ps.setString(4, uuid.toString());
            ps.setBigDecimal(5, size(size));
            ps.setTimestamp(6, Timestamp.from(at));
            ps.executeUpdate();
        }
    }

    public static void deleteRecord(
            Connection c, FishId fish, SeasonId season, String league, UUID uuid)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "DELETE FROM records WHERE fish_id = ? AND season = ? AND league = ? AND uuid = ?")) {
            ps.setString(1, fish.toString());
            ps.setInt(2, season.value());
            ps.setString(3, league);
            ps.setString(4, uuid.toString());
            ps.executeUpdate();
        }
    }

    /** Top n players per (species, league) for the whole season. */
    public static List<RecordRow> topRecords(Connection c, SeasonId season, int n)
            throws SQLException {
        List<RecordRow> rows = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT t.fish_id, t.league, t.uuid, COALESCE(p.name, '?'), t.size, t.caught_at FROM ("
                                + " SELECT fish_id, league, uuid, size, caught_at,"
                                + " ROW_NUMBER() OVER (PARTITION BY fish_id, league ORDER BY size DESC, caught_at, uuid) AS rn"
                                + " FROM records WHERE season = ?) t LEFT JOIN players p ON p.uuid = t.uuid WHERE t.rn <= ?")) {
            ps.setInt(1, season.value());
            ps.setInt(2, n);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String league = rs.getString(2);
                    UUID player = UUID.fromString(rs.getString(3));
                    String name = rs.getString(4);
                    double sizeValue = rs.getBigDecimal(5).doubleValue();
                    Instant at = rs.getTimestamp(6).toInstant();
                    parse(rs.getString(1))
                            .ifPresent(
                                    f ->
                                            rows.add(
                                                    new RecordRow(
                                                            f, league, player, name, sizeValue,
                                                            at)));
                }
            }
        }
        return rows;
    }

    public static java.util.Optional<Double> leagueBest(
            Connection c, FishId fish, SeasonId season, String league, UUID id)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT size FROM records WHERE fish_id=? AND season=? AND league=? AND uuid=?")) {
            ps.setString(1, fish.toString());
            ps.setInt(2, season.value());
            ps.setString(3, league);
            ps.setString(4, id.toString());
            try (var rs = ps.executeQuery()) {
                return rs.next()
                        ? java.util.Optional.of(rs.getDouble(1))
                        : java.util.Optional.empty();
            }
        }
    }

    /** My rank in that league (from 1). 0 if there is no record. */
    public static int rank(Connection c, FishId fish, SeasonId season, String league, UUID uuid)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT 1 + (SELECT COUNT(*) FROM records r2 WHERE r2.fish_id = r.fish_id AND r2.season = r.season"
                                + " AND r2.league = r.league AND (r2.size > r.size OR (r2.size = r.size AND (r2.caught_at < r.caught_at OR (r2.caught_at=r.caught_at AND r2.uuid < r.uuid)))))"
                                + " FROM records r WHERE r.fish_id = ? AND r.season = ? AND r.league = ? AND r.uuid = ?")) {
            ps.setString(1, fish.toString());
            ps.setInt(2, season.value());
            ps.setString(3, league);
            ps.setString(4, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // ------------------------------------------------------------------ aquarium

    public static AquariumState aquarium(Connection c, SeasonId season) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT points, species_count, stage FROM aquarium_state WHERE season = ?")) {
            ps.setInt(1, season.value());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new AquariumState(rs.getLong(1), rs.getInt(2), rs.getInt(3))
                        : AquariumState.EMPTY;
            }
        }
    }

    /**
     * Donates one fish (inside a transaction). true if the species is donated to the server for the
     * first time.
     *
     * @param itemUuid the ID if it is a unique-ID item (the caller changes the ledger state)
     */
    public static boolean donate(
            Connection c,
            SeasonId season,
            UUID uuid,
            FishId fish,
            double size,
            int quality,
            @Nullable UUID itemUuid,
            int points)
            throws SQLException {
        boolean firstSpecies = registerSpecies(c, season, uuid, fish);
        logDonations(
                c,
                season,
                uuid,
                List.of(new Donation(fish, size, quality, itemUuid, points)),
                firstSpecies ? 1 : 0);
        return firstSpecies;
    }

    /** One history row. The transaction also updates the unique item ledger, when applicable. */
    public record Donation(FishId fish, double size, int quality, @Nullable UUID uid, int points) {}

    public static boolean registerSpecies(Connection c, SeasonId season, UUID uuid, FishId fish)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO aquarium_species (season, fish_id, first_donor) VALUES (?, ?, ?)")) {
            ps.setInt(1, season.value());
            ps.setString(2, fish.toString());
            ps.setString(3, uuid.toString());
            return ps.executeUpdate() == 1;
        }
    }

    /** Keep a history row per fish, but update totals once even for a full box. */
    public static void logDonations(
            Connection c, SeasonId season, UUID uuid, List<Donation> rows, int added)
            throws SQLException {
        long total = 0;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO aquarium_donation (season, uuid, fish_id, size, quality, item_uuid, points) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (Donation row : rows) {
                ps.setInt(1, season.value());
                ps.setString(2, uuid.toString());
                ps.setString(3, row.fish().toString());
                ps.setBigDecimal(4, size(row.size()));
                ps.setInt(5, row.quality());
                if (row.uid() == null) ps.setNull(6, Types.VARCHAR);
                else ps.setString(6, row.uid().toString());
                ps.setInt(7, row.points());
                total += row.points();
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO aquarium_state (season, points, species_count) VALUES (?, ?, ?)"
                                + " ON DUPLICATE KEY UPDATE points = points + VALUES(points),"
                                + " species_count = species_count + VALUES(species_count), updated_at = CURRENT_TIMESTAMP(3)")) {
            ps.setInt(1, season.value());
            ps.setLong(2, total);
            ps.setInt(3, added);
            ps.executeUpdate();
        }
    }

    /** Stages never go down within a season. true if actually raised (only once across servers). */
    public static boolean raiseStage(Connection c, SeasonId season, int stage) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE aquarium_state SET stage = ?, updated_at = CURRENT_TIMESTAMP(3) WHERE season = ? AND stage < ?")) {
            ps.setInt(1, stage);
            ps.setInt(2, season.value());
            ps.setInt(3, stage);
            return ps.executeUpdate() == 1;
        }
    }

    /** One credit per player and fish, including direct and quest donations. */
    public static Map<FishId, Integer> donorsByFish(Connection c, SeasonId season)
            throws SQLException {
        Map<FishId, Integer> donors = new HashMap<>();
        try (var ps =
                c.prepareStatement(
                        "SELECT fish_id, COUNT(DISTINCT uuid) FROM aquarium_donation WHERE season=? GROUP BY fish_id")) {
            ps.setInt(1, season.value());
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    int count = rs.getInt(2);
                    parse(rs.getString(1)).ifPresent(id -> donors.put(id, count));
                }
            }
        }
        return donors;
    }

    public static int donorGoal(Connection c, SeasonId season, int cap) throws SQLException {
        try (var ps = c.prepareStatement("SELECT COUNT(*) FROM player_season WHERE season=?")) {
            ps.setInt(1, season.value());
            try (var rs = ps.executeQuery()) {
                rs.next();
                return Math.clamp(rs.getLong(1), 1, cap);
            }
        }
    }

    /** Species donated this season (in donation order). */
    public static List<SpeciesRow> species(Connection c, SeasonId season) throws SQLException {
        List<SpeciesRow> rows = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT s.fish_id, s.first_donor, COALESCE(p.name, '?'), s.donated_at FROM aquarium_species s"
                                + " LEFT JOIN players p ON p.uuid = s.first_donor WHERE s.season = ? ORDER BY s.donated_at, s.fish_id")) {
            ps.setInt(1, season.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID donor = UUID.fromString(rs.getString(2));
                    String name = rs.getString(3);
                    Instant at = rs.getTimestamp(4).toInstant();
                    parse(rs.getString(1))
                            .ifPresent(f -> rows.add(new SpeciesRow(f, donor, name, at)));
                }
            }
        }
        return rows;
    }

    /** Release record (release_log, proposed). */
    public static void logRelease(
            Connection c,
            SeasonId season,
            UUID uuid,
            FishId fish,
            double size,
            int quality,
            @Nullable UUID itemUuid)
            throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO release_log (season, uuid, fish_id, size, quality, item_uuid) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, season.value());
            ps.setString(2, uuid.toString());
            ps.setString(3, fish.toString());
            ps.setBigDecimal(4, size(size));
            ps.setInt(5, quality);
            if (itemUuid == null) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, itemUuid.toString());
            }
            ps.executeUpdate();
        }
    }

    /** Re-aggregates from donation records (/harbor collection aquarium recount). */
    public static void recount(Connection c, SeasonId season) throws SQLException {
        // Restore missing first-donor rows from the same source as the point totals.
        try (var ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO aquarium_species (season,fish_id,first_donor,donated_at)"
                                + " SELECT d.season,d.fish_id,d.uuid,d.donated_at FROM aquarium_donation d"
                                + " JOIN (SELECT MIN(id) AS first_id FROM aquarium_donation WHERE season = ?"
                                + " GROUP BY fish_id) firsts ON firsts.first_id = d.id")) {
            ps.setInt(1, season.value());
            ps.executeUpdate();
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO aquarium_state (season, points, species_count)"
                                + " SELECT ?, COALESCE(SUM(points), 0), COUNT(DISTINCT fish_id) FROM aquarium_donation WHERE season = ?"
                                + " ON DUPLICATE KEY UPDATE points = VALUES(points), species_count = VALUES(species_count)")) {
            ps.setInt(1, season.value());
            ps.setInt(2, season.value());
            ps.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ helpers

    private static BigDecimal size(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP);
    }

    private static Optional<FishId> parse(String raw) {
        try {
            return Optional.of(FishId.parse(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
