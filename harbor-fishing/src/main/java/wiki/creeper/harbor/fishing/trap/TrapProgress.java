package wiki.creeper.harbor.fishing.trap;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.PlayerComponent;

/** Only manual harvests create progress. Never replay a grant or infer a harvest from mail. */
final class TrapProgress {
    private TrapProgress() {}

    record Batch(String ref, long trap, RegionId region, List<HarborItem.Fish> fish) {
        Batch {
            fish = List.copyOf(fish);
            if (fish.isEmpty()) throw new IllegalArgumentException("Empty trap harvest");
        }
    }

    static boolean ready(ServerRole role, Predicate<String> enabled, boolean replay) {
        return role == ServerRole.MAIN
                && enabled.test("Harbor-Quest")
                && enabled.test("Harbor-Collection")
                && enabled.test("Harbor-Jobs")
                && (!replay || enabled.test("Harbor-World"));
    }

    /** This is a progress receipt, never an inventory material. */
    record State(List<Batch> pending, Set<String> credited) {
        static final State EMPTY = new State(List.of(), Set.of());

        State {
            pending = List.copyOf(pending);
            credited = Set.copyOf(credited);
        }

        State credit(Batch batch) {
            if (credited.contains(batch.ref())) return this;
            var next = new HashSet<>(credited);
            next.add(batch.ref());
            return new State(
                    pending.stream().filter(b -> !b.ref().equals(batch.ref())).toList(), next);
        }
    }

    static final PlayerComponent<State> COMPONENT =
            new PlayerComponent<>("trap_progress", TrapProgress::load, TrapProgress::acknowledge);

    /** Called on the same connection as the locked catch removal and all mail inserts. */
    static void stage(Connection c, UUID owner, int season, Batch batch) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO fishing_trap_progress(owner,season,ref_id,payload) VALUES (?,?,?,?)")) {
            ps.setObject(1, owner);
            ps.setInt(2, season);
            ps.setString(3, batch.ref());
            ps.setString(4, Json.GSON.toJson(batch));
            ps.executeUpdate();
        }
    }

    private static State load(Connection c, UUID owner, SeasonId season) throws SQLException {
        var entries = new ArrayList<Batch>();
        try (var ps =
                c.prepareStatement(
                        "SELECT payload FROM fishing_trap_progress WHERE owner=? AND season=? ORDER BY created_at,ref_id")) {
            ps.setObject(1, owner);
            ps.setInt(2, season.value());
            try (var rs = ps.executeQuery()) {
                while (rs.next()) entries.add(Json.GSON.fromJson(rs.getString(1), Batch.class));
            }
        }
        return entries.isEmpty() ? State.EMPTY : new State(entries, Set.of());
    }

    private static void acknowledge(Connection c, UUID owner, SeasonId season, State state)
            throws SQLException {
        if (state.credited().isEmpty()) return;
        try (var ps =
                c.prepareStatement(
                        "DELETE FROM fishing_trap_progress WHERE owner=? AND season=? AND ref_id=?")) {
            ps.setObject(1, owner);
            ps.setInt(2, season.value());
            for (var ref : state.credited()) {
                ps.setString(3, ref);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
