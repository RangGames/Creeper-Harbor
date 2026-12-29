package wiki.creeper.harbor.world;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.world.api.ChartService;
import wiki.creeper.harbor.world.api.FishingSpot;
import wiki.creeper.harbor.world.api.FishingSpotService;
import wiki.creeper.harbor.world.api.HousingService;
import wiki.creeper.harbor.world.api.RegionService;
import wiki.creeper.harbor.world.api.RideService;
import wiki.creeper.harbor.world.api.SeaEventService;
import wiki.creeper.harbor.world.api.ShipService;
import wiki.creeper.harbor.world.api.TreasureService;
import wiki.creeper.harbor.world.bridge.NpcBridge;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.bridge.SeasonBridge;
import wiki.creeper.harbor.world.chart.ChartManager;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.command.WorldCommands;
import wiki.creeper.harbor.world.content.DecorDef;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.content.ShipDef;
import wiki.creeper.harbor.world.content.WorldContent;
import wiki.creeper.harbor.world.env.AmbienceManager;
import wiki.creeper.harbor.world.env.EnvironmentManager;
import wiki.creeper.harbor.world.housing.DecorManager;
import wiki.creeper.harbor.world.housing.HousingManager;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.ServerRouter;
import wiki.creeper.harbor.world.region.WorldIndex;
import wiki.creeper.harbor.world.ride.RideManager;
import wiki.creeper.harbor.world.sea.GhostShipController;
import wiki.creeper.harbor.world.sea.SeaEventManager;
import wiki.creeper.harbor.world.sea.SeaEventScheduler;
import wiki.creeper.harbor.world.sea.TournamentManager;
import wiki.creeper.harbor.world.ship.ShipManager;
import wiki.creeper.harbor.world.spot.SpotManager;
import wiki.creeper.harbor.world.spot.SpotWaypoints;
import wiki.creeper.harbor.world.treasure.TreasureManager;

/**
 * Harbor-World (docs 20 chapter 8): rules of places and movement. Region detection, entry
 * conditions and push-back, sea charts, environment debuffs, ships and rides, fish schools,
 * treasure maps, the sea event scheduler (storms, ghost ships, great fish migrations, weekly
 * fishing tournaments), and housing (plots, permissions, visits, likes, decor, personal aquarium
 * slots). Implements and registers the Fishing extension points RegionKeyResolver and
 * TreasureDropHook; other modules use only the services and events in {@code
 * wiki.creeper.harbor.world.api}.
 */
public final class HarborWorldPlugin extends HarborModule {

    private @Nullable HousingManager docks;
    private @Nullable TreasureManager treasures;
    private @Nullable DecorManager decorManager;
    private @Nullable VoyageGuide guide;
    private @Nullable ShipManager ships;
    private @Nullable RideManager rides;
    private @Nullable AmbienceManager ambience;
    private @Nullable SeaEventManager events;

    @Override
    public String moduleId() {
        return "world";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        WorldContent.TYPES.forEach(ctx::contentType);
        registerChecks(ctx);
        ctx.playerComponent(RegionManager.COMPONENT);
        ctx.playerComponent(TreasureManager.HISTORY);

        ServicesManager sm = getServer().getServicesManager();
        Objects.requireNonNull(sm.load(JobsService.class), "Harbor-Jobs가 켜져 있어야 합니다");
        FishingService fishing =
                Objects.requireNonNull(sm.load(FishingService.class), "Harbor-Fishing이 켜져 있어야 합니다");
        boolean npc = getServer().getPluginManager().getPlugin("Harbor-Npc") != null;
        Function<UUID, CompletableFuture<Integer>> bestTier =
                npc ? NpcBridge::bestTier : uuid -> CompletableFuture.completedFuture(0);

        WorldKit kit = new WorldKit(this, api, ctx.tasks(), getSLF4JLogger());
        ServerRouter router = new ServerRouter(kit);
        RegionManager regions = new RegionManager(kit, router);
        SpotManager spots = new SpotManager(kit);
        ChartManager charts = new ChartManager(kit, regions, spots::all);
        Payments payments = Payments.create(kit);
        ShipManager ship = new ShipManager(kit, regions, payments);
        EnvironmentManager env = new EnvironmentManager(kit, regions);
        AmbienceManager amb = new AmbienceManager(kit, regions);
        this.ambience = amb;
        TreasureManager treasure = new TreasureManager(kit, regions);
        this.treasures = treasure;
        SeaEventManager sea = new SeaEventManager(kit, regions);
        TournamentManager tournament = new TournamentManager(kit);
        GhostShipController ghosts = new GhostShipController(kit, regions, treasure);
        SeaEventScheduler scheduler = new SeaEventScheduler(kit, sea, tournament);
        HousingManager housing = new HousingManager(kit, router, bestTier);
        DecorManager decor = new DecorManager(kit, housing, payments, bestTier);
        this.docks = housing;
        this.decorManager = decor;
        housing.useDecor(decor::buildingTool, decor::openShop);
        housing.usePayments(payments);
        RideManager ride =
                new RideManager(kit, regions, npc ? NpcBridge::location : id -> Optional.empty());
        this.ships = ship;
        this.rides = ride;
        this.events = sea;

        regions.hooks(
                new RegionManager.Hooks() {
                    @Override
                    public void onChunk(Player player, WorldIndex.Entry region, int cx, int cz) {
                        charts.onChunk(player, region, cx, cz);
                    }

                    @Override
                    public @Nullable HarborId shipType(Player player) {
                        return ship.shipType(player);
                    }

                    @Override
                    public boolean islandFishing(Location at) {
                        return housing.plotAt(at)
                                .filter(plot -> !plot.theme().equals("default"))
                                .isPresent();
                    }

                    @Override
                    public Optional<FishingSpot> school(@Nullable Player shooter, Location bobber) {
                        return spots.school(shooter, bobber);
                    }

                    @Override
                    public boolean stormAt(Location bobber) {
                        return sea.stormAt(bobber).isPresent();
                    }
                });
        ship.seaEvents(sea);
        sea.controllers(ghosts, tournament);

        for (Listener l :
                new Listener[] {
                    router,
                    regions,
                    regions.barrier(),
                    charts,
                    ship,
                    env,
                    amb,
                    treasure,
                    sea,
                    tournament,
                    ghosts,
                    housing,
                    housing.safety(),
                    housing.shore(),
                    housing.protection(),
                    housing.presence(),
                    housing.plates(),
                    decor,
                    decor.placement(),
                    decor.crafting(),
                    ride
                }) {
            ctx.listen(l);
        }
        ctx.listen(new ReloadListener(kit, regions, charts, spots));
        // Navigation and exploration tools (conch, compass, telescope)
        wiki.creeper.harbor.world.tool.WorldBossWatch bossWatch =
                new wiki.creeper.harbor.world.tool.WorldBossWatch();
        bossWatch.start(api);
        ctx.listen(new wiki.creeper.harbor.world.tool.WorldTools(kit, regions, sea, bossWatch));
        ctx.handoffBlocker(ship.handoffBlocker());
        ctx.handoffBlocker(ride.handoffBlocker());
        ctx.handoffBlocker(treasure.handoffBlocker());
        // Decor cleanup right before the save (it has side effects, so last, after the deny checks)

        fishing.registerRegionResolver(regions);
        fishing.registerTreasureHook(treasure);

        // Region index: content with module types is re-read after enable, so build it once more on
        // the
        // next tick
        kit.setIndex(WorldIndex.build(api.content().snapshot()));
        var _ =
                ctx.tasks()
                        .sync(
                                () -> {
                                    kit.setIndex(WorldIndex.build(api.content().snapshot()));
                                    regions.refreshAll();
                                    charts.clearCache();
                                });

        boolean islandOnly =
                api.infra()
                                .serverId()
                                .equals(kit.balance().b().string("world.housing.server").orElse(""))
                        && !api.infra()
                                .serverId()
                                .equals(
                                        kit.balance()
                                                .b()
                                                .string("world.housing.return_server")
                                                .orElse("play"));
        DimensionWorlds.ensure(kit);
        regions.start();
        spots.start();
        new SpotWaypoints(kit, regions, spots).start();
        ship.start(islandOnly);
        env.start();
        amb.start();
        treasure.start();
        sea.start();
        if (!islandOnly) scheduler.start();
        housing.start();
        decor.start();
        ride.start();

        WorldCommands commands =
                new WorldCommands(
                        kit, regions, charts, ship, housing, decor, ride, sea, scheduler, spots);
        guide = commands.guide();
        ctx.listen(commands.guide());
        var admin = commands.adminCommand();
        if (!islandOnly && api.infra().serverId().equals("play")) {
            var _ =
                    kit.tasks()
                            .later(
                                    160,
                                    () -> {
                                        var _ =
                                                wiki.creeper.harbor.world.terrain.NavigationMap
                                                        .install(kit)
                                                        .exceptionally(
                                                                failure -> {
                                                                    kit.log()
                                                                            .error(
                                                                                    "Navigation map installation incomplete",
                                                                                    failure);
                                                                    return null;
                                                                });
                                    });
            var islands =
                    new wiki.creeper.harbor.world.islet.Islets(
                            ctx, kit, regions, ship, commands.guide());
            admin.then(islands.adminCommand());
            sm.register(
                    wiki.creeper.harbor.world.api.IsletService.class,
                    islands,
                    this,
                    ServicePriority.Normal);
            getLifecycleManager()
                    .registerEventHandler(
                            LifecycleEvents.COMMANDS, e -> islands.register(e.registrar()));
        }
        ctx.adminCommand(admin);
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            commands.registerPlayerCommands(event.registrar());
                            new wiki.creeper.harbor.world.housing.CatchGallery(kit, sea, housing)
                                    .register(event.registrar());
                        });

        sm.register(RegionService.class, regions, this, ServicePriority.Normal);
        sm.register(ChartService.class, charts, this, ServicePriority.Normal);
        sm.register(
                wiki.creeper.harbor.core.api.ChartMapSource.class,
                charts,
                this,
                ServicePriority.Normal);
        sm.register(TreasureService.class, treasure, this, ServicePriority.Normal);
        sm.register(
                wiki.creeper.harbor.world.api.TreasureHistory.class,
                treasure,
                this,
                ServicePriority.Normal);
        sm.register(ShipService.class, ship, this, ServicePriority.Normal);
        sm.register(SeaEventService.class, sea, this, ServicePriority.Normal);
        sm.register(FishingSpotService.class, spots, this, ServicePriority.Normal);
        sm.register(HousingService.class, housing, this, ServicePriority.Normal);
        sm.register(
                wiki.creeper.harbor.world.api.AquariumSouvenirs.class,
                decor::openSouvenirs,
                this,
                ServicePriority.Normal);
        sm.register(
                wiki.creeper.harbor.core.api.FleetPort.class,
                new wiki.creeper.harbor.core.api.FleetPort() {
                    @Override
                    public java.util.concurrent.CompletableFuture<Boolean> visit(
                            org.bukkit.entity.Player p, java.util.UUID id) {
                        return housing.visit(p, id, false)
                                .thenApply(result -> result != HousingService.VisitResult.NO_PLOT);
                    }

                    @Override
                    public void refresh(long plot) {
                        housing.refreshFleet(plot);
                    }
                },
                this,
                ServicePriority.Normal);
        sm.register(RideService.class, ride, this, ServicePriority.Normal);

        if (npc) {
            NpcBridge.registerActions(
                    this,
                    commands::yard,
                    housing::home,
                    decor::openShop,
                    p -> ride.boardOrChoose(p, null),
                    p -> commands.chartDialog(p, null));
        }
        if (getServer().getPluginManager().getPlugin("Harbor-Season") != null) {
            SeasonBridge.register();
        }
    }

    /** Content checks that need the server API (block and entity names). */
    private static void registerChecks(ModuleContext ctx) {
        ctx.contentCheck(
                DecorDef.TYPE,
                (d, check) -> {
                    String raw = d.material();
                    if (raw != null) {
                        Material m = Material.matchMaterial(raw);
                        if (m == null
                                || ((d.kind() == DecorDef.Kind.BLOCK
                                                || d.kind() == DecorDef.Kind.TANK)
                                        && !m.isBlock())) {
                            check.error("알 수 없는 블록 '" + raw + "'");
                        }
                    }
                });
        ctx.contentCheck(
                ShipDef.TYPE,
                (s, check) -> {
                    try {
                        var _ = EntityType.valueOf(s.entityName());
                    } catch (IllegalArgumentException e) {
                        check.error("보트 종류가 없습니다: " + s.entityName());
                    }
                });
        ctx.contentCheck(
                SeaEventDef.TYPE,
                (e, check) -> {
                    SeaEventDef.Ghost ghost = e.ghost();
                    if (ghost == null) {
                        return;
                    }
                    for (SeaEventDef.PirateMob m : ghost.mobs()) {
                        checkItem(m.weapon(), check);
                        checkItem(m.helmet(), check);
                    }
                });
    }

    private static void checkItem(
            @Nullable String key, wiki.creeper.harbor.common.content.ContentCheck.Context check) {
        if (key != null && Material.matchMaterial(key) == null) {
            check.error("알 수 없는 아이템 '" + key + "'");
        }
    }

    /**
     * Content reload: builds the new index fully on a virtual thread, swaps it in and recomputes
     * every player's region (even inside a locked region, enforcement starts from the next move).
     */
    public static final class ReloadListener implements Listener {

        private final WorldKit kit;
        private final RegionManager regions;
        private final ChartManager charts;
        private final SpotManager spots;

        ReloadListener(
                WorldKit kit, RegionManager regions, ChartManager charts, SpotManager spots) {
            this.kit = kit;
            this.regions = regions;
            this.charts = charts;
            this.spots = spots;
        }

        @EventHandler
        public void onReload(ContentReloadedEvent event) {
            var snapshot = event.snapshot();
            var _ =
                    kit.tasks()
                            .supplyAsync(() -> WorldIndex.build(snapshot))
                            .thenAcceptAsync(
                                    index -> {
                                        kit.setIndex(index);
                                        charts.clearCache();
                                        spots.reset();
                                        regions.refreshAll();
                                    },
                                    kit.tasks().main());
        }
    }

    @Override
    protected void disable() {
        if (docks != null) docks.finishBuilds();
        if (treasures != null) treasures.shutdown();
        if (guide != null) guide.shutdown();
        ShipManager s = ships;
        if (s != null) {
            s.shutdown();
        }
        RideManager r = rides;
        if (r != null) {
            r.shutdown();
        }
        SeaEventManager e = events;
        if (e != null) {
            e.shutdown();
        }
        AmbienceManager a = ambience;
        if (a != null) {
            a.stop();
        }
        DecorManager d = decorManager;
        if (d != null) {
            d.flushCredits(true);
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
