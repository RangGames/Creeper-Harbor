package wiki.creeper.harbor.collection.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.item.FishLedger;

/** Shared SQL path for direct donations, the donation box and quest deliveries. */
final class AquariumTx {
    private AquariumTx() {}

    record Specimen(FishId fish, Grade grade, Quality quality, double size, @Nullable UUID uid) {}

    /** The season row serializes the first donor decision and the personal point limit. */
    static int[] record(
            Connection c,
            SeasonId season,
            UUID donor,
            List<Specimen> fish,
            AquariumRules rules,
            boolean allowTransferred)
            throws SQLException {
        lockSeason(c, season);
        var counts = CollectionRepository.donationCounts(c, donor, season, true);
        Set<FishId> seen = new HashSet<>();
        Set<UUID> unique = new HashSet<>();
        List<CollectionRepository.Donation> rows = new java.util.ArrayList<>(fish.size());
        int[] points = new int[fish.size()];
        int added = 0;
        for (int i = 0; i < fish.size(); i++) {
            Specimen specimen = fish.get(i);
            if (specimen.uid() != null && !unique.add(specimen.uid()))
                throw new SQLException("Repeated unique fish in a single donation");
            ledger(c, specimen.uid(), allowTransferred);
            FishId id = specimen.fish();
            boolean counted = counts.merge(id, 1, Integer::sum) <= rules.perPlayerSpeciesCap();
            boolean first =
                    seen.add(id) && CollectionRepository.registerSpecies(c, season, donor, id);
            if (first) added++;
            int score =
                    counted
                            ? rules.pointsFor(specimen.grade(), specimen.quality().stars(), first)
                            : 0;
            points[i] = score;
            rows.add(
                    new CollectionRepository.Donation(
                            id,
                            specimen.size(),
                            specimen.quality().stars(),
                            specimen.uid(),
                            score));
        }
        CollectionRepository.logDonations(c, season, donor, rows, added);
        return points;
    }

    private static void ledger(Connection c, @Nullable UUID uid, boolean allowTransferred)
            throws SQLException {
        if (uid == null
                || FishLedger.transition(c, uid, FishLedger.State.ACTIVE, FishLedger.State.DONATED))
            return;
        // Legacy API callers may already have transitioned a delivery. A second donation of that
        // UID must still fail, even if it occurs in the same batch.
        if (allowTransferred
                && FishLedger.state(c, uid)
                        .filter(s -> s == FishLedger.State.DONATED)
                        .isPresent()) {
            try (var ps =
                    c.prepareStatement(
                            "SELECT 1 FROM aquarium_donation WHERE item_uuid = ? LIMIT 1 FOR UPDATE")) {
                ps.setString(1, uid.toString());
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) return;
                }
            }
        }
        throw new SQLException("Fish ledger rejected an inactive or repeated donation");
    }

    static void lockSeason(Connection c, SeasonId season) throws SQLException {
        // The insert or no-op update acquires an exclusive InnoDB lock until commit.
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO aquarium_state (season, points, species_count) VALUES (?, 0, 0)"
                                + " ON DUPLICATE KEY UPDATE season = season")) {
            ps.setInt(1, season.value());
            ps.executeUpdate();
        }
    }
}
