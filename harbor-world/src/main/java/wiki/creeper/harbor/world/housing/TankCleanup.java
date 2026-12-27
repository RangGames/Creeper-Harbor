package wiki.creeper.harbor.world.housing;

import com.google.gson.Gson;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.DisplayAnchor;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.content.DecorDef;

/**
 * The reset command may run off-host or while the island server is down. Keep a durable, per-plot
 * list until the host has safely removed the tagged blocks. All SQL is off-thread.
 */
final class TankCleanup {
    private static final Gson JSON = new Gson();

    record Cell(String world, int x, int y, int z, String decor) {
        Cell(DisplayAnchor a) {
            this(a.world(), a.x(), a.y(), a.z(), a.decor().toString());
        }
    }

    private record Batch(UUID token, List<Cell> cells) {}

    private record Job(HousingRepository.PlotRow plot, String raw, List<DisplayAnchor> active) {}

    private record ChunkPos(int x, int z) {}

    private final WorldKit kit;
    private final PlotStore store;
    private final Set<Long> running = new HashSet<>();
    private @Nullable Tanks tanks;

    TankCleanup(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    void useTanks(Tanks handler) {
        this.tanks = handler;
    }

    void start() {
        // Retry after lost invalidations and on host startup (proposed interval).
        if (HousingWorld.hostedHere(kit)) {
            var _ =
                    kit.tasks()
                            .timer(
                                    20,
                                    20 * 60,
                                    () -> {
                                        var _ = recover(0L);
                                    });
        }
    }

    // The caller has locked housing_plot and is about to clear its anchors.
    static void enqueue(Connection c, long id) throws SQLException {
        var removed = HousingRepository.anchors(c, id);
        if (removed.isEmpty()) return;
        List<Cell> cells = new ArrayList<>();
        try (var ps =
                c.prepareStatement(
                        "SELECT pending_tanks FROM housing_plot WHERE plot_id=? FOR UPDATE")) {
            ps.setLong(1, id);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Missing dock for tank cleanup");
                String raw = rs.getString(1);
                if (raw != null) cells.addAll(JSON.fromJson(raw, Batch.class).cells());
            }
        }
        for (DisplayAnchor a : removed) {
            Cell cell = new Cell(a);
            if (!cells.contains(cell)) cells.add(cell);
        }
        try (var ps =
                c.prepareStatement("UPDATE housing_plot SET pending_tanks=? WHERE plot_id=?")) {
            ps.setString(1, JSON.toJson(new Batch(UUID.randomUUID(), cells)));
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }

    private static List<Job> read(Connection c, long id) throws SQLException {
        List<Job> jobs = new ArrayList<>();
        String query =
                "SELECT plot_id, pending_tanks FROM housing_plot WHERE pending_tanks IS NOT NULL";
        try (var ps = c.prepareStatement(id == 0 ? query : query + " AND plot_id=?")) {
            if (id != 0) ps.setLong(1, id);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    long plot = rs.getLong(1);
                    var row = HousingRepository.byId(c, plot).orElseThrow();
                    jobs.add(new Job(row, rs.getString(2), HousingRepository.anchors(c, plot)));
                }
            }
        }
        return jobs;
    }

    CompletableFuture<Void> recover(long id) {
        if (!HousingWorld.hostedHere(kit)) return CompletableFuture.completedFuture(null);
        return kit.api()
                .database()
                .async(c -> read(c, id))
                .thenComposeAsync(
                        jobs ->
                                CompletableFuture.allOf(
                                        jobs.stream()
                                                .map(this::clean)
                                                .toArray(CompletableFuture<?>[]::new)),
                        kit.tasks().main())
                .exceptionally(
                        error -> {
                            kit.log().warn("Dock tank cleanup will be retried", error);
                            return null;
                        });
    }

    private CompletableFuture<Void> clean(Job job) {
        var plot = store.info(job.plot());
        long id = plot.plotId();
        var handler = tanks;
        World world = kit.bukkitWorld(plot.world());
        if (world == null || handler == null || running.contains(id))
            return CompletableFuture.completedFuture(null);
        var cells = JSON.fromJson(job.raw(), Batch.class).cells();
        Set<ChunkPos> chunks = new HashSet<>();
        for (Cell cell : cells) {
            if (!valid(plot, world, cell)) continue;
            var decor =
                    kit.api().content().snapshot().all(DecorDef.TYPE).values().stream()
                            .filter(
                                    d ->
                                            d.id().toString().equals(cell.decor())
                                                    && d.kind() == DecorDef.Kind.TANK)
                            .findFirst()
                            .orElseThrow();
            int reach = Math.max(decor.size().get(0), decor.size().get(2)) - 1;
            for (int x = (cell.x() - reach) >> 4; x <= (cell.x() + reach) >> 4; x++) {
                for (int z = (cell.z() - reach) >> 4; z <= (cell.z() + reach) >> 4; z++) {
                    chunks.add(new ChunkPos(x, z));
                }
            }
        }
        var ready =
                CompletableFuture.allOf(
                        chunks.stream()
                                .map(pos -> world.getChunkAtAsync(pos.x(), pos.z()))
                                .toArray(CompletableFuture<?>[]::new));
        running.add(id);
        return ready.thenComposeAsync(
                        v -> {
                            var protectedSlots = new ArrayList<>(job.active());
                            store.state(id)
                                    .ifPresent(state -> protectedSlots.addAll(state.anchors));
                            for (Cell cell : cells) {
                                if (valid(plot, world, cell))
                                    handler.retire(world, plot, cell, protectedSlots);
                            }
                            return kit.api()
                                    .database()
                                    .asyncVoid(
                                            c -> {
                                                // Never acknowledge a different reset which
                                                // happened while chunks were loading.
                                                try (var ps =
                                                        c.prepareStatement(
                                                                "UPDATE housing_plot SET pending_tanks=NULL WHERE plot_id=? AND pending_tanks=?")) {
                                                    ps.setLong(1, id);
                                                    ps.setString(2, job.raw());
                                                    ps.executeUpdate();
                                                }
                                            });
                        },
                        kit.tasks().main())
                .whenCompleteAsync((done, error) -> running.remove(id), kit.tasks().main());
    }

    private static boolean valid(PlotInfo plot, World world, Cell cell) {
        return plot.contains(cell.world(), cell.x(), cell.z())
                && cell.y() >= world.getMinHeight()
                && cell.y() < world.getMaxHeight();
    }
}
