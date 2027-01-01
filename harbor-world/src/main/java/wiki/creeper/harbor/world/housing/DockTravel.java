package wiki.creeper.harbor.world.housing;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;
import wiki.creeper.harbor.world.region.ServerRouter;

/** One arrival policy for transfers, the waiting area and visits within the same world. */
final class DockTravel {
    private final WorldKit kit;
    private final PlotStore store;
    private final DockSafety safety;
    private final HousingReturn returns;
    private final ServerRouter router;
    final DockRequests requests;

    DockTravel(
            WorldKit kit,
            PlotStore store,
            DockSafety safety,
            HousingReturn returns,
            ServerRouter router,
            DockRequests requests) {
        this.requests = requests;
        this.kit = kit;
        this.store = store;
        this.safety = safety;
        this.returns = returns;
        this.router = router;
    }

    void register() {
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc"))
            CutsceneGuard.register(kit, store, requests);
    }

    CompletableFuture<Boolean> prepare(Player player, Location target) {
        World world = target.getWorld();
        if (world == null || !store.isHousingWorld(world))
            return CompletableFuture.completedFuture(true);
        var cell = PlotGrid.cellAt(target.getX(), target.getZ(), kit.balance().housingCell());
        return store.loadById(PlotGrid.index(cell.x(), cell.z()))
                .thenCompose(
                        found -> {
                            if (found.isEmpty() || !canArrive(player, target, found.get()))
                                return CompletableFuture.completedFuture(false);
                            var state = found.get();
                            if (world.isChunkLoaded(
                                    target.getBlockX() >> 4, target.getBlockZ() >> 4))
                                return CompletableFuture.completedFuture(
                                        land(world, player, target, state));
                            return world.getChunkAtAsync(target)
                                    .thenApplyAsync(
                                            chunk -> land(world, player, target, state),
                                            kit.tasks().main());
                        });
    }

    private boolean canArrive(Player player, Location target, PlotState state) {
        var plot = state.info;
        return player.isOnline()
                && !plot.theme().equals("default")
                && plot.contains(plot.world(), target.getX(), target.getZ())
                && store.state(plot.plotId()).orElse(null) == state
                && PlotPresence.allowed(player, state);
    }

    private boolean land(World world, Player player, Location target, PlotState state) {
        if (!canArrive(player, target, state)) return false;
        int floor = kit.balance().housingFloorY();
        IslandStyle.prepare(world, state.info, floor);
        Location safe = DockSafety.find(world, state.info, floor + 1);
        if (safe == null) return false;
        target.setX(safe.getX());
        target.setY(safe.getY());
        target.setZ(safe.getZ());
        target.setYaw(safe.getYaw());
        target.setPitch(safe.getPitch());
        return true;
    }

    private static final class CutsceneGuard {
        static void register(WorldKit kit, PlotStore store, DockRequests requests) {
            var npcs =
                    Bukkit.getServicesManager().load(wiki.creeper.harbor.npc.api.NpcService.class);
            if (npcs != null)
                npcs.registerBusyCheck(
                        kit.plugin(),
                        "housing",
                        player ->
                                store.isHousingWorld(player.getWorld())
                                        || requests.busy(player.getUniqueId()));
        }

        static boolean playing(Player player) {
            var scenes =
                    Bukkit.getServicesManager()
                            .load(wiki.creeper.harbor.npc.api.CutsceneService.class);
            return scenes != null && scenes.playing(player).isPresent();
        }
    }

    /** Named visits, including a gallery choice, use the same trip and access checks. */
    void visit(Player player, String name, GalleryRecords.@Nullable Stop exhibit) {
        var trip = requests.begin(player.getUniqueId());
        var current = kit.api().dialogs().reserve(player);
        World origin = player.getWorld();
        var ownerId =
                exhibit == null
                        ? kit.api().database().async(c -> HousingRepository.uuidByName(c, name))
                        : CompletableFuture.completedFuture(Optional.of(exhibit.ownerId()));
        var _ =
                ownerId.thenComposeAsync(
                                owner ->
                                        owner.isEmpty()
                                                ? CompletableFuture.completedFuture(
                                                        Optional.<PlotState>empty())
                                                : store.loadOwner(owner.get()),
                                kit.tasks().main())
                        .whenCompleteAsync(
                                (state, error) -> {
                                    if (!trip.finish()
                                            || !current.getAsBoolean()
                                            || player.isDead()
                                            || !origin.equals(player.getWorld())) return;
                                    if (error != null)
                                        kit.log().warn("Dock visit lookup failed", error);
                                    if (!player.hasPermission("harbor.world.housing")
                                            || error != null
                                            || state == null) {
                                        kit.send(player, "world.housing.failed");
                                    } else if (state.isEmpty()) {
                                        kit.send(
                                                player,
                                                "world.housing.not_found",
                                                Placeholder.unparsed("name", name));
                                    } else if (store.state(state.get().info.plotId()).orElse(null)
                                                    != state.get()
                                            || (exhibit != null
                                                    && !exhibit.matches(state.get().info))
                                            || !PlotPresence.allowed(player, state.get())) {
                                        kit.send(player, "world.housing.closed");
                                    } else {
                                        go(player, state.get().info);
                                        return;
                                    }
                                    safety.returnIfWaiting(player);
                                },
                                kit.tasks().main());
    }

    boolean go(Player player, PlotInfo plot) {
        if (!player.isOnline()) return false;
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")
                && CutsceneGuard.playing(player)) {
            kit.send(player, "core.handoff.blocked.cutscene");
            return false;
        }
        if (plot.theme().equals("default")) {
            if (!plot.owner().equals(player.getUniqueId())) {
                kit.send(player, "world.housing.closed");
                return false;
            }
            if (!HousingWorld.hostedHere(kit)) {
                returns.remember(player);
                return router.send(
                        player,
                        returns.entry(plot),
                        kit.balance().b().string("world.housing.server").orElse(null),
                        "dock_choice");
            }
            if (!safety.enterWaiting(player) && kit.api().infra().serverId().equals("island")) {
                kit.send(player, "world.route.failed");
                return false;
            }
            IslandStyle.choose(kit, store, player, plot, requests, this::go);
            return false;
        }
        World here = WorldKit.loc(player).getWorld();
        if (here != null && !store.isHousingWorld(here) && !safety.staging(here)) {
            returns.remember(player);
        }
        String server = kit.balance().b().string("world.housing.server").orElse(null);
        var trip = requests.begin(player.getUniqueId());
        boolean started =
                router.send(
                        player, returns.entry(plot), server, "housing", ignored -> trip.cancel());
        if (!started) trip.cancel();
        return started;
    }
}
