package wiki.creeper.harbor.world.treasure;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.TreasureHistory;

/** The map UID is the sole payment key. Recovery reads this journal without reissuing rewards. */
final class TreasureJournal {
    private TreasureJournal() {}

    record Letter(String refId, SqlConsumer enqueue) {}

    static CompletableFuture<Result<List<Long>, LedgerError>> claim(
            WorldKit kit,
            UUID mapId,
            UUID uuid,
            String region,
            String site,
            String tier,
            long gold,
            List<Letter> letters) {
        int season = kit.season();
        String ref = mapId.toString();
        SqlConsumer insert = settlement(mapId, uuid, season, region, site, tier, gold, letters);
        // With 0 gold there is no ledger entry, so atomic() cannot be used (an empty list throws).
        // Database.asyncVoid also wraps the entire settlement in one transaction.
        return gold > 0
                ? kit.api()
                        .currency()
                        .atomic(
                                List.of(
                                        new LedgerEntry(
                                                uuid,
                                                Currency.GOLD,
                                                gold,
                                                LedgerReason.TREASURE,
                                                ref)),
                                insert)
                : kit.api()
                        .database()
                        .asyncVoid(insert)
                        .handleAsync(
                                (v, e) -> {
                                    if (e == null) {
                                        return Result.<List<Long>, LedgerError>ok(List.of());
                                    }
                                    Throwable cause = e.getCause() == null ? e : e.getCause();
                                    return Result.<List<Long>, LedgerError>err(
                                            cause instanceof LedgerException le
                                                    ? le.error()
                                                    : LedgerError.DATABASE);
                                },
                                kit.tasks().main());
    }

    static SqlConsumer settlement(
            UUID mapId,
            UUID uuid,
            int season,
            String region,
            String site,
            String tier,
            long gold,
            List<Letter> letters) {
        var rewards = List.copyOf(letters);
        if (rewards.isEmpty()) throw new IllegalArgumentException("Missing treasure salvage");
        return c -> {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "INSERT INTO treasure_claim (map_uid, uuid, season, region_id, site_id, tier, gold) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setObject(1, mapId);
                ps.setObject(2, uuid);
                ps.setInt(3, season);
                ps.setString(4, region);
                ps.setString(5, site);
                ps.setString(6, tier);
                ps.setLong(7, gold);
                ps.executeUpdate();
            } catch (SQLException e) {
                if (e.getErrorCode() != 1062) throw e;
                throw new LedgerException(LedgerError.DUPLICATE, "이미 수령한 지도");
            }
            // Any insert failure rolls the map, the ledger and all preceding letters back.
            for (Letter reward : rewards) reward.enqueue().accept(c);
        };
    }

    static CompletableFuture<Void> record(
            FlagService flags, UUID player, boolean committed, String site, String tier) {
        if (committed
                && !site.equals("floating_barrel")
                && !tier.equals("floating")
                && !flags.hasPlayer(player, "journey/dig")) {
            return flags.setPlayer(player, FlagService.Scope.SEASON, "journey/dig");
        }
        return CompletableFuture.completedFuture(null);
    }

    /** Each receipt must release its trade guard before the next one can start. */
    static CompletableFuture<Boolean> deliver(
            List<Letter> letters, Function<String, CompletableFuture<Boolean>> claim) {
        var done = CompletableFuture.completedFuture(true);
        for (Letter letter : letters) {
            done = done.thenCompose(all -> claim.apply(letter.refId()).thenApply(ok -> all && ok));
        }
        return done;
    }

    /** Use the same exclusions as the vault and count a mixed barrel tag only once. */
    static TreasureHistory.Totals totals(Connection connection, UUID player, int season)
            throws SQLException {
        try (PreparedStatement p =
                connection.prepareStatement(
                        "SELECT COUNT(*), COUNT(CASE WHEN site_id='floating_barrel' OR tier='floating' THEN 1 END) "
                                + "FROM treasure_claim WHERE uuid=? AND season=?")) {
            p.setObject(1, player);
            p.setInt(2, season);
            try (var rows = p.executeQuery()) {
                if (!rows.next()) return TreasureHistory.Totals.EMPTY;
                long barrels = rows.getLong(2);
                return new TreasureHistory.Totals(
                        Math.clamp(rows.getLong(1) - barrels, 0, Integer.MAX_VALUE),
                        Math.clamp(barrels, 0, Integer.MAX_VALUE));
            }
        }
    }

    static long latest(Connection connection, UUID player, int season) throws SQLException {
        try (PreparedStatement p =
                connection.prepareStatement(
                        "SELECT UNIX_TIMESTAMP(MAX(claimed_at)) FROM treasure_claim "
                                + "WHERE uuid = ? AND season = ? AND site_id <> 'floating_barrel' AND tier <> 'floating'")) {
            p.setObject(1, player);
            p.setInt(2, season);
            try (var rows = p.executeQuery()) {
                return rows.next() ? rows.getLong(1) * 1000L : 0L;
            }
        }
    }
}
