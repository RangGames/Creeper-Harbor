package wiki.creeper.harbor.fishing.forge;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.PlayerComponent;

final class ForgeStore {
    private ForgeStore() {}

    record Snapshot(long revision, String payload) implements PlayerComponent.InventoryBound {}

    static final PlayerComponent<Snapshot> DATA =
            new PlayerComponent<>(
                    "fishing_forge",
                    ForgeStore::load,
                    (c, id, season, state) -> {
                        if (state.revision() > 0) write(c, id, state);
                    });

    private static Snapshot load(Connection c, UUID id, SeasonId season) throws SQLException {
        try (var ps =
                c.prepareStatement("SELECT revision,payload FROM fishing_forge WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return new Furnace().snapshot(0, season.value());
                var saved = new Snapshot(rs.getLong(1), rs.getString(2));
                return Furnace.read(saved, season.value())
                        .snapshot(saved.revision(), season.value());
            }
        }
    }

    // A queued autosave must never replace a newer ledger commit.
    static void write(Connection c, UUID id, Snapshot next) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO fishing_forge(uuid,revision,payload) VALUES(?,?,?) ON DUPLICATE KEY UPDATE payload=IF(revision<VALUES(revision),VALUES(payload),payload),revision=GREATEST(revision,VALUES(revision))")) {
            ps.setString(1, id.toString());
            ps.setLong(2, next.revision());
            ps.setString(3, next.payload());
            ps.executeUpdate();
        }
    }

    /** Charge only against the exact checkpoint that the player confirmed. */
    static void settle(Connection c, UUID id, Snapshot expected, Snapshot next)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "UPDATE fishing_forge SET revision=?,payload=? WHERE uuid=? AND revision=? AND payload=?")) {
            ps.setLong(1, next.revision());
            ps.setString(2, next.payload());
            ps.setString(3, id.toString());
            ps.setLong(4, expected.revision());
            ps.setString(5, expected.payload());
            if (ps.executeUpdate() != 1) throw new SQLException("Stale forge revision");
        }
    }

    /** Quit can arrive while a hammer debit is running. Preserve any intervening harvests too. */
    static void afterQuit(
            Connection c,
            UUID id,
            SeasonId season,
            Snapshot before,
            wiki.creeper.harbor.common.content.type.Balance balance,
            java.util.List<Furnace.Source> sources)
            throws SQLException {
        var saved = load(c, id, season);
        var base = saved.revision() >= before.revision() ? saved : before;
        var f = Furnace.read(base, season.value());
        for (var source : sources)
            f.roll(
                    balance,
                    source,
                    java.util.concurrent.ThreadLocalRandom.current().nextInt(10000));
        write(c, id, f.snapshot(base.revision() + sources.size(), season.value()));
    }
}
