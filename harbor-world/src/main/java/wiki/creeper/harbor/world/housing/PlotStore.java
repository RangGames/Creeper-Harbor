package wiki.creeper.harbor.world.housing;

import static wiki.creeper.harbor.core.api.FleetPort.CHANGED;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlFunction;
import wiki.creeper.harbor.core.api.FleetPort.PlotChanged;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.DisplayAnchor;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.event.PlotLoadedEvent;
import wiki.creeper.harbor.world.api.event.PlotUnloadedEvent;
import wiki.creeper.harbor.world.content.WorldBalance;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Store of loaded plots. Loads plot rows from the DB (including expansion by reputation tier),
 * unloads empty plots whose owner is absent, and finds the plot at a position. Admin reset and
 * owner change also clear the cache here. Main thread only.
 */
final class PlotStore {

    private final WorldKit kit;
    private final Function<UUID, CompletableFuture<Integer>> bestTier;
    private final Map<Long, PlotState> loaded = new HashMap<>();
    private final Map<UUID, Long> byOwner = new HashMap<>();
    private final TankCleanup cleanup;
    private long generation;
    private final Set<Long> loading = new HashSet<>();
    private java.util.function.Consumer<PlotState> changed = s -> {};
    private Runnable touched = () -> {};

    PlotStore(WorldKit kit, Function<UUID, CompletableFuture<Integer>> bestTier) {
        this.kit = kit;
        this.cleanup = new TankCleanup(kit, this);
        this.bestTier = bestTier;
    }

    // A private, unregistered cache for the console trial. Never publish a test plot.
    static PlotStore isolated(WorldKit kit, PlotInfo info) {
        var store = new PlotStore(kit, id -> CompletableFuture.completedFuture(0));
        store.loaded.put(info.plotId(), new PlotState(info, List.of(), 0));
        return store;
    }

    // ------------------------------------------------------------------ world

    String worldId() {
        return kit.balance().housingWorld();
    }

    boolean isHousingWorld(World world) {
        return kit.worldId(world).equals(worldId());
    }

    private @Nullable World world() {
        return kit.bukkitWorld(worldId());
    }

    // ------------------------------------------------------------------ cross-server sync

    /** Called on the main thread after any plot setting changed here or elsewhere. */
    void onTouched(Runnable hook) {
        this.touched = hook;
    }

    /** Called on the main thread after another server changed a loaded plot. */
    void onChanged(java.util.function.Consumer<PlotState> hook) {
        this.changed = hook;
    }

    void useTanks(Tanks tanks) {
        cleanup.useTanks(tanks);
    }

    void subscribe() {
        cleanup.start();
        kit.api()
                .bus()
                .subscribe(
                        CHANGED,
                        envelope -> {
                            if (envelope.server().equals(kit.api().infra().serverId())) {
                                return;
                            }
                            PlotChanged change = envelope.payload();
                            kit.tasks().main().execute(() -> onChanged(change));
                        });
    }

    /** Call after committing to the DB (any thread). */
    void publishChanged(long plotId, boolean drop) {
        kit.api().bus().publish(CHANGED, new PlotChanged(plotId, drop));
        kit.tasks().main().execute(touched);
    }

    /**
     * Main-thread queue. A failed write leaves the previous value visible and releases its
     * successor.
     */
    <T> CompletableFuture<Void> change(PlotState state, SqlFunction<T> write, Consumer<T> apply) {
        long id = state.info.plotId();
        UUID owner = state.info.owner();
        var result =
                state.pending
                        .thenComposeAsync(
                                ignored -> {
                                    if (loaded.get(id) != state
                                            || !owner.equals(state.info.owner()))
                                        return CompletableFuture.<T>failedFuture(
                                                new IllegalStateException("Stale dock edit"));
                                    return kit.api()
                                            .database()
                                            .async(
                                                    c -> {
                                                        HousingRepository.requireOwner(
                                                                c, id, owner);
                                                        return write.apply(c);
                                                    });
                                },
                                kit.tasks().main())
                        .thenAcceptAsync(
                                value -> {
                                    if (loaded.get(id) == state) apply.accept(value);
                                    else onChanged(new PlotChanged(id, false));
                                    publishChanged(id, false);
                                },
                                kit.tasks().main());
        state.edits++;
        state.pending = result.handle((done, error) -> null);
        return result.copy();
    }

    void refreshFleet(long id) {
        publishChanged(id, false);
        onChanged(new PlotChanged(id, false));
    }

    private void onChanged(PlotChanged change) {
        touched.run();
        long plotId = change.plotId();
        PlotState state = loaded.get(plotId);
        if (change.drop()) {
            var _ = invalidate(plotId);
            return;
        }
        if (state == null) return;
        long version = ++state.accessVersion;
        state.rights = Map.of();
        var expected = state.info;
        var profile = state.profile;
        var _ =
                kit.api()
                        .database()
                        .async(
                                c -> {
                                    Optional<HousingRepository.PlotRow> r =
                                            HousingRepository.byId(c, plotId);
                                    return r.isEmpty()
                                            ? Optional.<Object[]>empty()
                                            : Optional.of(
                                                    new Object[] {
                                                        r.get(), ProfileRepository.load(c, plotId)
                                                    });
                                })
                        .thenAcceptAsync(
                                raw -> {
                                    Optional<HousingRepository.PlotRow> row =
                                            raw.map(o -> (HousingRepository.PlotRow) o[0]);
                                    if (loaded.get(plotId) != state
                                            || state.accessVersion != version) {
                                        return; // It was unloaded or reloaded in the meantime
                                    }
                                    if (row.isEmpty()
                                            || !row.get().owner().equals(state.info.owner())) {
                                        drop(state);
                                        return;
                                    }
                                    if (!state.info.equals(expected)
                                            || !state.profile.equals(profile)) {
                                        // A newer local mutation or a concurrent reload won this
                                        // race.
                                        onChanged(change);
                                        return;
                                    }
                                    state.info = info(row.get());
                                    state.rights = row.get().rights();
                                    state.profile = (PlotProfile) raw.get()[1];
                                    changed.accept(state);
                                },
                                kit.tasks().main());
    }

    CompletableFuture<Optional<PlotState>> settle(PlotInfo plot, String theme) {
        return kit.api()
                .database()
                .asyncVoid(
                        c -> {
                            try (var ps =
                                    c.prepareStatement(
                                            "UPDATE housing_plot SET theme=? WHERE plot_id=? AND owner=? AND theme='default'")) {
                                ps.setString(1, theme);
                                ps.setLong(2, plot.plotId());
                                ps.setObject(3, plot.owner());
                                ps.executeUpdate();
                            }
                        })
                .thenComposeAsync(
                        v -> {
                            PlotState cached = ofOwner(plot.owner());
                            if (cached != null) drop(cached);
                            publishChanged(plot.plotId(), true);
                            return loadOwner(plot.owner());
                        },
                        kit.tasks().main());
    }

    CompletableFuture<Long> createIsland(UUID owner, int tier) {
        WorldBalance b = kit.balance();
        int size =
                PlotGrid.size(
                        0, tier, b.housingLargeTier(), b.housingBaseSize(), b.housingLargeSize());
        int cell = b.housingCell();
        int y = b.housingFloorY() + 1;
        return kit.api()
                .database()
                .async(
                        c ->
                                HousingRepository.create(
                                        c,
                                        owner,
                                        size,
                                        n -> {
                                            var bounds =
                                                    PlotGrid.bounds(PlotGrid.cell(n), cell, size);
                                            return new double[] {
                                                bounds.centerX() + 0.5,
                                                y,
                                                bounds.centerZ() + 12.5,
                                                180
                                            };
                                        }));
    }

    private void drop(PlotState state) {
        long id = state.info.plotId();
        if (loaded.remove(id, state)) {
            byOwner.remove(state.info.owner(), id);
            Bukkit.getPluginManager().callEvent(new PlotUnloadedEvent(state.info));
        }
    }

    // ------------------------------------------------------------------ loading

    PlotInfo info(HousingRepository.PlotRow row) {
        WorldBalance b = kit.balance();
        PlotGrid.Bounds bounds =
                PlotGrid.bounds(
                        new PlotGrid.Cell(row.gridX(), row.gridZ()), b.housingCell(), row.size());
        return new PlotInfo(
                row.plotId(),
                row.owner(),
                row.ownerName(),
                row.gridX(),
                row.gridZ(),
                row.size(),
                row.theme(),
                row.policy(),
                row.likes(),
                worldId(),
                bounds.minX(),
                bounds.minZ(),
                bounds.maxX(),
                bounds.maxZ(),
                row.spawnX(),
                row.spawnY(),
                row.spawnZ(),
                row.spawnYaw(),
                row.members(),
                row.builders());
    }

    /** Loads the plot row (unchanged if already loaded). */
    CompletableFuture<Optional<PlotState>> loadById(long plotId) {
        PlotState existing = loaded.get(plotId);
        if (existing != null) {
            return CompletableFuture.completedFuture(Optional.of(existing));
        }
        long version = generation;
        return kit.api()
                .database()
                .async(
                        c -> {
                            Optional<HousingRepository.PlotRow> row =
                                    HousingRepository.byId(c, plotId);
                            return row.isEmpty()
                                    ? Optional.<Object[]>empty()
                                    : Optional.of(
                                            new Object[] {
                                                row.get(),
                                                HousingRepository.anchors(c, plotId),
                                                ProfileRepository.load(c, plotId)
                                            });
                        })
                .thenComposeAsync(
                        raw ->
                                version == generation
                                        ? CompletableFuture.completedFuture(install(raw))
                                        : loadById(plotId),
                        kit.tasks().main());
    }

    CompletableFuture<Optional<PlotState>> loadOwner(UUID owner) {
        Long id = byOwner.get(owner);
        if (id != null && loaded.containsKey(id)) {
            return CompletableFuture.completedFuture(Optional.ofNullable(loaded.get(id)));
        }
        long version = generation;
        return kit.api()
                .database()
                .async(
                        c -> {
                            Optional<HousingRepository.PlotRow> row =
                                    HousingRepository.byOwner(c, owner);
                            return row.isEmpty()
                                    ? Optional.<Object[]>empty()
                                    : Optional.of(
                                            new Object[] {
                                                row.get(),
                                                HousingRepository.anchors(c, row.get().plotId()),
                                                ProfileRepository.load(c, row.get().plotId())
                                            });
                        })
                .thenComposeAsync(
                        raw ->
                                version == generation
                                        ? CompletableFuture.completedFuture(install(raw))
                                        : loadOwner(owner),
                        kit.tasks().main());
    }

    @SuppressWarnings("unchecked")
    private Optional<PlotState> install(Optional<Object[]> raw) {
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        HousingRepository.PlotRow row = (HousingRepository.PlotRow) raw.get()[0];
        List<DisplayAnchor> anchors = (List<DisplayAnchor>) raw.get()[1];
        PlotState existing = loaded.get(row.plotId());
        if (existing != null) {
            return Optional.of(existing);
        }
        PlotState state = new PlotState(info(row), anchors, row.redstone());
        state.profile = (PlotProfile) raw.get()[2];
        state.rights = row.rights();
        loaded.put(row.plotId(), state);
        byOwner.put(row.owner(), row.plotId());
        Bukkit.getPluginManager().callEvent(new PlotLoadedEvent(state.info));
        growIfNeeded(state);
        return Optional.of(state);
    }

    /**
     * Expands if the best cross-season reputation tier meets the threshold (never shrinks, D11).
     */
    private void growIfNeeded(PlotState state) {
        WorldBalance b = kit.balance();
        var _ =
                bestTier.apply(state.info.owner())
                        .thenAcceptAsync(
                                tier -> {
                                    if (loaded.get(state.info.plotId()) != state) {
                                        return; // It was unloaded in the meantime
                                    }
                                    int size =
                                            PlotGrid.size(
                                                    state.info.size(),
                                                    tier,
                                                    b.housingLargeTier(),
                                                    b.housingBaseSize(),
                                                    b.housingLargeSize());
                                    if (size <= state.info.size()) {
                                        return;
                                    }
                                    long id = state.info.plotId();
                                    var _ =
                                            kit.api()
                                                    .database()
                                                    .asyncVoid(
                                                            c ->
                                                                    HousingRepository.updateSize(
                                                                            c, id, size));
                                    PlotInfo old = state.info;
                                    PlotGrid.Bounds bounds =
                                            PlotGrid.bounds(
                                                    new PlotGrid.Cell(old.gridX(), old.gridZ()),
                                                    b.housingCell(),
                                                    size);
                                    state.info =
                                            new PlotInfo(
                                                    old.plotId(),
                                                    old.owner(),
                                                    old.ownerName(),
                                                    old.gridX(),
                                                    old.gridZ(),
                                                    size,
                                                    old.theme(),
                                                    old.visitPolicy(),
                                                    old.likes(),
                                                    old.world(),
                                                    bounds.minX(),
                                                    bounds.minZ(),
                                                    bounds.maxX(),
                                                    bounds.maxZ(),
                                                    old.spawnX(),
                                                    old.spawnY(),
                                                    old.spawnZ(),
                                                    old.spawnYaw(),
                                                    old.members(),
                                                    old.builders());
                                    changed.accept(state);
                                    Player owner = Bukkit.getPlayer(old.owner());
                                    if (owner != null) {
                                        kit.send(
                                                owner,
                                                "world.housing.grown",
                                                Placeholder.unparsed("size", String.valueOf(size)));
                                    }
                                },
                                kit.tasks().main());
    }

    /** Replaces the cached plot bounds after a size change (the DB row is already updated). */
    void resize(PlotState state, int size) {
        PlotInfo old = state.info;
        PlotGrid.Bounds bounds =
                PlotGrid.bounds(
                        new PlotGrid.Cell(old.gridX(), old.gridZ()),
                        kit.balance().housingCell(),
                        size);
        state.info =
                new PlotInfo(
                        old.plotId(),
                        old.owner(),
                        old.ownerName(),
                        old.gridX(),
                        old.gridZ(),
                        size,
                        old.theme(),
                        old.visitPolicy(),
                        old.likes(),
                        old.world(),
                        bounds.minX(),
                        bounds.minZ(),
                        bounds.maxX(),
                        bounds.maxZ(),
                        old.spawnX(),
                        old.spawnY(),
                        old.spawnZ(),
                        old.spawnYaw(),
                        old.members(),
                        old.builders());
        changed.accept(state);
    }

    /** Every minute: unloads plots whose owner is absent and that have nobody inside. */
    void unloadIdle() {
        World world = world();
        for (PlotState state : List.copyOf(loaded.values())) {
            if (!state.pending.isDone() || Bukkit.getPlayer(state.info.owner()) != null) {
                continue;
            }
            boolean occupied = false;
            if (world != null) {
                for (Player p : world.getPlayers()) {
                    Location at = WorldKit.loc(p);
                    if (state.info.contains(state.info.world(), at.getX(), at.getZ())) {
                        occupied = true;
                        break;
                    }
                }
            }
            if (!occupied) {
                drop(state);
            }
        }
    }

    // ------------------------------------------------------------------ lookup

    Optional<PlotState> stateAt(Location location) {
        return stateAt(location, true);
    }

    Optional<PlotState> stateAt(Location location, boolean loadMissing) {
        World w = location.getWorld();
        if (w == null || !isHousingWorld(w)) {
            return Optional.empty();
        }
        PlotGrid.Cell cell =
                PlotGrid.cellAt(location.getX(), location.getZ(), kit.balance().housingCell());
        long id = PlotGrid.index(cell.x(), cell.z());
        PlotState state = loaded.get(id);
        if (state == null) {
            if (loadMissing && loading.add(id)) {
                var _ = loadById(id).whenComplete((r, e) -> loading.remove(id));
            }
            return Optional.empty();
        }
        return state.info.contains(state.info.world(), location.getX(), location.getZ())
                ? Optional.of(state)
                : Optional.empty();
    }

    Optional<PlotState> state(long plotId) {
        return Optional.ofNullable(loaded.get(plotId));
    }

    /** The owner's loaded plot (null if none). */
    @Nullable PlotState ofOwner(UUID owner) {
        Long id = byOwner.get(owner);
        return id == null ? null : loaded.get(id);
    }

    int loadedCount() {
        return loaded.size();
    }

    // ------------------------------------------------------------------ admin commands

    private CompletableFuture<Void> invalidate(long id) {
        generation++;
        PlotState state = loaded.get(id);
        if (state != null) drop(state);
        var cleared = cleanup.recover(id);
        // Online occupants need their new permissions even when nobody opens the menu again.
        if (state != null && world() != null) {
            var _ = loadById(id).thenAccept(found -> found.ifPresent(changed));
        }
        return cleared;
    }

    CompletableFuture<Boolean> adminReset(UUID owner) {
        return administer(owner, null);
    }

    CompletableFuture<Boolean> adminTransfer(UUID from, UUID to) {
        return administer(from, to);
    }

    private CompletableFuture<Boolean> administer(UUID from, @Nullable UUID to) {
        var current = ofOwner(from);
        var before = current == null ? CompletableFuture.completedFuture(null) : current.pending;
        var displays =
                kit.api().service(wiki.creeper.harbor.world.api.PlotDisplays.class).orElse(null);
        return before.thenComposeAsync(
                        ignored ->
                                kit.api()
                                        .database()
                                        .async(c -> PlotAdmin.run(c, from, to, displays)),
                        kit.tasks().main())
                .thenComposeAsync(
                        moved -> {
                            if (moved.isEmpty()) return CompletableFuture.completedFuture(false);
                            long id = moved.get();
                            var result = invalidate(id);
                            publishChanged(id, true);
                            return result.thenApply(done -> true);
                        },
                        kit.tasks().main());
    }
}
