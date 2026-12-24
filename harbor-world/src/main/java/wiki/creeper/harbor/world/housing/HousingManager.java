package wiki.creeper.harbor.world.housing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.DisplayAnchor;
import wiki.creeper.harbor.world.api.HousingService;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.api.TankBounds;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.api.event.PlotLoadedEvent;
import wiki.creeper.harbor.world.content.DecorDef;
import wiki.creeper.harbor.world.region.ServerRouter;

/**
 * Housing (personal dock, docs 20 8.4 'housing', '12. world · housing · traps' chapter 4).
 *
 * <ul>
 *   <li>Layout: one isolated island per account in the harbor_islands world, in spiral order,
 *       created on the first /부두
 *   <li>Size: 32×32 by default, expanded around the center to 128×128 when the best cross-season
 *       reputation tier (NPC ReputationService.bestTier, D11) is 4 or higher (never shrinks)
 *   <li>Protection: block place/break/interact, pistons, liquid flow, explosions and entity spawns
 *       are confined to the plot bounds. Limits of 30 entities · 20 redstone components (plugin
 *       decor Display·Interaction excluded)
 *   <li>Permissions: owner, co-builders (housing_member), visitors (adventure mode). Visit policy
 *       public · builders only (instead of friends) · private
 *   <li>Likes: once a day per visitor per plot. Likes from accounts sharing the owner's IP (Common
 *       AccountLinkReader) are not counted (proposed)
 * </ul>
 *
 * <p>Loading and lookup are handled by {@link PlotStore}, protection by {@link PlotProtection} (a
 * separately registered Listener), permission checks by {@link PlotAccess}, settings and likes by
 * {@link PlotActions}; this class handles HousingService, travel and game modes.
 */
public final class HousingManager implements HousingService, Listener {

    /** A loaded plot. */
    static final class PlotState {
        PlotInfo info;
        List<DisplayAnchor> anchors;
        int redstone;
        PlotProfile profile = PlotProfile.EMPTY;

        PlotState(PlotInfo info, List<DisplayAnchor> anchors, int redstone) {
            this.info = info;
            this.anchors = new ArrayList<>(anchors);
            this.redstone = redstone;
        }
    }

    private final WorldKit kit;
    private final ServerRouter router;
    private final Function<UUID, CompletableFuture<Integer>> bestTier;
    private final PlotStore store;
    private final PlotActions actions;
    private final PlotProtection protection;
    private final HousingReturn returns;
    private final DockSafety safety;
    private final PlotPresence presence;
    private final PlotSettings plotSettings;
    private final HousingMenu menu;
    private final PlotPlates plates;
    private final PlotGuestbook guestbook;
    private final PlotExpansion expansion;
    private final Map<UUID, GameMode> savedMode = new HashMap<>();

    /**
     * @param bestTier best cross-season reputation tier (0 without NPC)
     */
    public HousingManager(
            WorldKit kit,
            ServerRouter router,
            Function<UUID, CompletableFuture<Integer>> bestTier) {
        this(kit, router, bestTier, new PlotStore(kit, bestTier));
    }

    HousingManager(
            WorldKit kit,
            ServerRouter router,
            Function<UUID, CompletableFuture<Integer>> bestTier,
            PlotStore store) {
        this.kit = kit;
        this.router = router;
        this.bestTier = bestTier;
        this.store = store;
        this.returns = new HousingReturn(kit, router);
        this.safety = new DockSafety(kit, store, returns);
        this.presence = new PlotPresence(kit, store, returns);
        this.actions = new PlotActions(kit, store, presence);
        this.protection = new PlotProtection(kit, store);

        this.plotSettings = new PlotSettings(kit, store, presence);
        this.plates = new PlotPlates(kit, store);
        this.guestbook = new PlotGuestbook(kit, store, presence);
        this.expansion = new PlotExpansion(kit, store, presence);
        this.menu =
                new HousingMenu(
                        kit, this, store, actions, plotSettings, presence, guestbook, expansion);
        store.onChanged(
                state -> {
                    presence.refresh(state);
                    refreshModes(state.info);
                });
        store.onTouched(plates::touch);
    }

    public Listener safety() {
        return safety;
    }

    /** Plot protection Listener (register it right after this object). */
    public Listener protection() {
        return protection;
    }

    /** Plot entry Listener: names, greetings, personal time and weather, bans. */
    public Listener presence() {
        return presence;
    }

    void onPlotEntry(java.util.function.Consumer<Player> callback) {
        presence.onEntry(callback);
    }

    /** Plot nameplates Listener (chunk loads in the housing world). */
    public Listener plates() {
        return plates;
    }

    /** Gold payments for paid plot expansion. */
    public void usePayments(wiki.creeper.harbor.world.bridge.Payments payments) {
        expansion.usePayments(payments);
    }

    /** Decor palette and shop for the /부두 메뉴 buttons. */
    public void useDecor(
            java.util.function.Consumer<Player> palette, java.util.function.Consumer<Player> shop) {
        menu.useDecor(palette, shop);
    }

    private CompletableFuture<Boolean> prepareArrival(Player player, Location target) {
        World world = target.getWorld();
        if (world == null || !isHousingWorld(world)) return CompletableFuture.completedFuture(true);
        var cell = PlotGrid.cellAt(target.getX(), target.getZ(), kit.balance().housingCell());
        return store.loadById(PlotGrid.index(cell.x(), cell.z()))
                .thenComposeAsync(
                        found -> {
                            if (found.isEmpty() || !player.isOnline())
                                return CompletableFuture.completedFuture(false);
                            var state = found.get();
                            var plot = state.info;
                            if (!plot.contains(plot.world(), target.getX(), target.getZ())
                                    || !PlotPresence.allowed(player, state))
                                return CompletableFuture.completedFuture(false);
                            return world.getChunkAtAsync(target)
                                    .thenApplyAsync(
                                            chunk -> {
                                                if (!player.isOnline()
                                                        || !PlotPresence.allowed(player, state)
                                                        || store.state(plot.plotId()).orElse(null)
                                                                != state) return false;
                                                IslandStyle.prepare(
                                                        world,
                                                        state.info,
                                                        kit.balance().housingFloorY());
                                                return true;
                                            },
                                            kit.tasks().main());
                        },
                        kit.tasks().main());
    }

    public void start() {
        HousingWorld.ensure(kit);
        World first = Bukkit.getWorlds().getFirst();
        router.docks(safety.staging(first) ? first.getSpawnLocation() : null, this::prepareArrival);
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")) CutsceneGuard.register(this);
        var _ = kit.tasks().timer(20 * 60, 20 * 60, store::unloadIdle);
        store.subscribe();
        plates.start();
        for (Player p : Bukkit.getOnlinePlayers()) {
            var _ = loadOwner(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ loading

    @Override
    public void refreshFleet(long id) {
        store.refreshFleet(id);
    }

    @Override
    public FleetWriter fleetWriter() {
        int cell = kit.balance().housingCell();
        int y = kit.balance().housingFloorY() + 1;
        return (c, owner, name, size, policy, crew) -> {
            if (size > cell - 2 || size < 32) throw new java.sql.SQLException("Fleet cell size");
            long id =
                    HousingRepository.create(
                            c,
                            owner,
                            size,
                            n -> {
                                var bounds = PlotGrid.bounds(PlotGrid.cell(n), cell, size);
                                return new double[] {
                                    bounds.centerX() + 0.5, y, bounds.centerZ() + 12.5, 180
                                };
                            });
            try (var ps =
                    c.prepareStatement(
                            "UPDATE housing_plot SET theme='fisher', size=GREATEST(size,?) WHERE plot_id=? AND owner=? AND theme IN ('default','fisher')")) {
                ps.setInt(1, size);
                ps.setLong(2, id);
                ps.setObject(3, owner);
                ps.executeUpdate();
            }
            HousingRepository.updatePolicy(c, id, policy);
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO housing_profile(plot_id,name) VALUES (?,?) ON DUPLICATE KEY UPDATE name=VALUES(name)")) {
                ps.setLong(1, id);
                ps.setString(2, name + " 선단 부두");
                ps.executeUpdate();
            }
            try (var ps = c.prepareStatement("DELETE FROM housing_member WHERE plot_id=?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO housing_member(plot_id,uuid,role) VALUES(?,?,?)")) {
                for (var entry : crew.entrySet()) {
                    ps.setLong(1, id);
                    ps.setObject(2, entry.getKey());
                    ps.setString(3, entry.getValue() ? "CREW" : "GUEST");
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return id;
        };
    }

    @Override
    public boolean isHousingWorld(World world) {
        return store.isHousingWorld(world);
    }

    PlotInfo info(HousingRepository.PlotRow row) {
        return store.info(row);
    }

    public CompletableFuture<Optional<PlotState>> loadOwner(UUID owner) {
        return store.loadOwner(owner);
    }

    Optional<PlotState> stateAt(Location location) {
        return store.stateAt(location);
    }

    Optional<PlotState> state(long plotId) {
        return store.state(plotId);
    }

    // ------------------------------------------------------------------ HousingService

    @Override
    public Optional<PlotInfo> plotAt(Location location) {
        return stateAt(location).map(s -> s.info);
    }

    @Override
    public Optional<PlotInfo> plotOf(UUID owner) {
        return Optional.ofNullable(store.ofOwner(owner)).map(s -> s.info);
    }

    @Override
    public CompletableFuture<Optional<PlotInfo>> loadPlot(UUID owner) {
        return loadOwner(owner).thenApply(s -> s.map(x -> x.info));
    }

    @Override
    public boolean can(Player player, PlotInfo plot, PlotPermission permission) {
        return PlotAccess.can(player, plot, permission);
    }

    @Override
    public List<DisplayAnchor> displayAnchors(long plotId) {
        PlotState s = store.state(plotId).orElse(null);
        return s == null ? List.of() : List.copyOf(s.anchors);
    }

    // ------------------------------------------------------------------ travel

    /** /부두: my plot (created if missing). */
    public void home(Player player) {
        UUID uuid = player.getUniqueId();
        var _ =
                loadOwner(uuid)
                        .thenCompose(
                                s ->
                                        s.isPresent()
                                                ? CompletableFuture.completedFuture(s)
                                                : create(player))
                        .thenAccept(
                                s -> {
                                    if (s.isEmpty()) {
                                        kit.send(player, "world.housing.failed");
                                        return;
                                    }
                                    go(player, s.get().info);
                                });
    }

    private CompletableFuture<Optional<PlotState>> create(Player player) {
        UUID uuid = player.getUniqueId();
        return bestTier.apply(uuid)
                .thenCompose(tier -> store.createIsland(uuid, tier))
                .thenCompose(id -> store.loadById(id))
                .thenApply(
                        s -> {
                            s.ifPresent(x -> kit.send(player, "world.housing.created"));
                            return s;
                        });
    }

    /** /부두 방문 &lt;name&gt;. */
    public void visit(Player player, String name) {
        var _ =
                kit.api()
                        .database()
                        .async(c -> HousingRepository.uuidByName(c, name))
                        .thenComposeAsync(
                                owner ->
                                        owner.isEmpty()
                                                ? CompletableFuture.completedFuture(
                                                        Optional.<PlotState>empty())
                                                : loadOwner(owner.get()),
                                kit.tasks().main())
                        .thenAccept(
                                s -> {
                                    if (s.isEmpty()) {
                                        kit.send(
                                                player,
                                                "world.housing.not_found",
                                                Placeholder.unparsed("name", name));
                                        return;
                                    }
                                    if (!PlotPresence.allowed(player, s.get())) {
                                        kit.send(player, "world.housing.closed");
                                        return;
                                    }
                                    go(player, s.get().info);
                                });
    }

    @Override
    public CompletableFuture<VisitResult> visit(Player player, UUID owner, boolean bypassPolicy) {
        return loadOwner(owner)
                .thenApply(
                        s -> {
                            if (s.isEmpty() || !player.isOnline()) {
                                return VisitResult.NO_PLOT;
                            }
                            if (!bypassPolicy && !PlotPresence.allowed(player, s.get())) {
                                kit.send(player, "world.housing.closed");
                                return VisitResult.CLOSED;
                            }
                            go(player, s.get().info);
                            return VisitResult.SENT;
                        });
    }

    @Override
    public CompletableFuture<Boolean> setMember(UUID owner, UUID member, boolean add) {
        return loadOwner(owner)
                .thenCompose(
                        s ->
                                s.isEmpty() || s.get().info.owner().equals(member)
                                        ? CompletableFuture.completedFuture(false)
                                        : actions.applyMember(s.get(), member, add)
                                                .thenApply(v -> true));
    }

    @Override
    public CompletableFuture<Boolean> setVisitPolicy(UUID owner, VisitPolicy policy) {
        return loadOwner(owner)
                .thenCompose(
                        s ->
                                s.isEmpty()
                                        ? CompletableFuture.completedFuture(false)
                                        : actions.applyPolicy(s.get(), policy)
                                                .thenApplyAsync(v -> true, kit.tasks().main()));
    }

    /** Admin command: goes to the plot regardless of the visit policy. */
    public void visitAsAdmin(Player player, PlotInfo plot) {
        go(player, plot);
    }

    /** /부두 나가기: back to where the player was before entering housing. */
    public void leave(Player player) {
        World world = WorldKit.loc(player).getWorld();
        if (world == null || (!isHousingWorld(world) && !safety.staging(world))) {
            kit.send(player, "world.housing.not_in_housing");
            return;
        }
        returns.leave(player);
    }

    private static final class CutsceneGuard {
        static void register(HousingManager housing) {
            var npcs =
                    Bukkit.getServicesManager().load(wiki.creeper.harbor.npc.api.NpcService.class);
            if (npcs != null)
                npcs.registerBusyCheck(
                        housing.kit.plugin(),
                        "housing",
                        player -> housing.isHousingWorld(player.getWorld()));
        }

        static boolean playing(Player player) {
            var scenes =
                    Bukkit.getServicesManager()
                            .load(wiki.creeper.harbor.npc.api.CutsceneService.class);
            return scenes != null && scenes.playing(player).isPresent();
        }
    }

    void go(Player player, PlotInfo plot) {
        if (!player.isOnline()) return;
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")
                && CutsceneGuard.playing(player)) {
            kit.send(player, "core.handoff.blocked.cutscene");
            return;
        }
        if (plot.theme().equals("default")) {
            if (plot.owner().equals(player.getUniqueId()))
                IslandStyle.choose(kit, store, player, plot, this::go);
            else kit.send(player, "world.housing.closed");
            return;
        }
        World here = WorldKit.loc(player).getWorld();
        if (here != null && !isHousingWorld(here) && !safety.staging(here)) {
            returns.remember(player);
        }
        String server = kit.balance().b().string("world.housing.server").orElse(null);
        router.send(player, returns.entry(plot), server, "housing");
    }

    // ------------------------------------------------------------------ menus and owner settings

    /** /부두 메뉴. */
    public void openMenu(Player player) {
        menu.hub(player);
    }

    /** /부두 둘러보기 [인기|방문|새]. */
    public void browse(Player player, String sort) {
        ProfileRepository.Sort s =
                switch (sort) {
                    case "방문" -> ProfileRepository.Sort.VISITS;
                    case "성장" -> ProfileRepository.Sort.LEVEL;
                    case "협업" -> ProfileRepository.Sort.TEAM;
                    case "최근" -> ProfileRepository.Sort.RECENT;
                    case "추천" -> ProfileRepository.Sort.LIKED;
                    case "주간" -> ProfileRepository.Sort.WEEK;
                    case "새" -> ProfileRepository.Sort.NEW;
                    default -> ProfileRepository.Sort.LIKES;
                };
        menu.browse(player, s, 0);
    }

    public void progress(Player player) {
        menu.progress(player);
    }

    public void activity(Player player) {
        menu.activity(player);
    }

    public void setName(Player player, String text) {
        plotSettings.setName(player, text);
    }

    public void setGreeting(Player player, String text) {
        plotSettings.setGreeting(player, text);
    }

    /** /부두 시간 &lt;새벽|낮|노을|밤|기본&gt;. */
    public void setTime(Player player, String value) {
        PlotProfile.Time time =
                switch (value) {
                    case "새벽" -> PlotProfile.Time.DAWN;
                    case "낮" -> PlotProfile.Time.DAY;
                    case "노을" -> PlotProfile.Time.SUNSET;
                    case "밤" -> PlotProfile.Time.NIGHT;
                    default -> PlotProfile.Time.DEFAULT;
                };
        plotSettings.setTime(player, time);
    }

    /** /부두 날씨 &lt;맑음|비|기본&gt;. */
    public void setWeather(Player player, String value) {
        PlotProfile.Weather weather =
                switch (value) {
                    case "맑음" -> PlotProfile.Weather.CLEAR;
                    case "비" -> PlotProfile.Weather.RAIN;
                    default -> PlotProfile.Weather.DEFAULT;
                };
        plotSettings.setWeather(player, weather);
    }

    public void kick(Player player, String name) {
        plotSettings.kick(player, name);
    }

    public void ban(Player player, String name, boolean add) {
        plotSettings.ban(player, name, add);
    }

    public void info(Player player) {
        plotSettings.info(player);
    }

    /** /부두 경계. */
    public void border(Player player) {
        presence.showBorder(player);
    }

    /** /부두 방명록. */
    public void guestbook(Player player) {
        guestbook.open(player);
    }

    /** /부두 방명록 쓰기 &lt;글&gt;. */
    public void writeGuestbook(Player player, String text) {
        guestbook.write(player, text);
    }

    /** /부두 확장. */
    public void expand(Player player) {
        expansion.ask(player);
    }

    /** /부두 랜덤: a random public plot other than the player's own. */
    public void randomVisit(Player player) {
        menu.randomVisit(player);
    }

    // ------------------------------------------------------------------ settings and likes

    public void settings(Player player) {
        actions.settings(player);
    }

    /** /부두 건축자 추가·제거 &lt;name&gt; (add/remove builder). */
    public void member(Player player, String name, boolean add) {
        actions.member(player, name, add);
    }

    /** /부두 입구: sets the current position inside my plot as the entry point. */
    public void setSpawn(Player player) {
        actions.setSpawn(player);
    }

    /** /부두 좋아요: likes the other player's plot the player is standing in. */
    public void like(Player player) {
        actions.like(player);
    }

    /** Admin command: reset (co-builders, tanks, likes). */
    public CompletableFuture<Boolean> adminReset(UUID owner) {
        return store.adminReset(owner);
    }

    /** Admin command: change owner (only if the recipient has no plot). */
    public CompletableFuture<Boolean> adminTransfer(UUID from, UUID to) {
        return store.adminTransfer(from, to);
    }

    // ------------------------------------------------------------------ redstone and tanks
    // (DecorManager)

    /** Tank geometry (set by DecorPlacement). */
    private @Nullable Tanks tanks;

    void useTanks(Tanks tanks) {
        this.tanks = tanks;
    }

    @Override
    public TankBounds tankOf(DisplayAnchor anchor) {
        Tanks t = tanks;
        return t == null ? TankBounds.of(anchor) : t.tankOf(anchor);
    }

    @Override
    public Optional<String> tankModel(DisplayAnchor anchor) {
        return kit.api()
                .content()
                .snapshot()
                .get(DecorDef.TYPE, anchor.decor())
                .map(DecorDef::tankModel);
    }

    @Override
    public List<Integer> tankModelSize(DisplayAnchor anchor) {
        return kit.api()
                .content()
                .snapshot()
                .get(DecorDef.TYPE, anchor.decor())
                .map(DecorDef::tankModelSize)
                .orElse(List.of(1, 1, 1));
    }

    void addAnchor(PlotState state, DisplayAnchor anchor) {
        state.anchors.add(anchor);
    }

    void removeAnchor(PlotState state, int slot) {
        state.anchors.removeIf(a -> a.slot() == slot);
    }

    // ------------------------------------------------------------------ game mode

    private boolean housing(@Nullable World world) {
        return world != null && isHousingWorld(world);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        var _ = loadOwner(event.getPlayer().getUniqueId());
        Player player = event.getPlayer();
        var _ = kit.tasks().later(5, () -> updateMode(player));
        var _ = kit.tasks().later(40, () -> updateMode(player));
        var _ =
                kit.tasks()
                        .later(
                                600,
                                () -> {
                                    if (player.isOnline() && safety.staging(player.getWorld())) {
                                        returns.leave(player);
                                    }
                                });
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        updateMode(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;
        // Player#getLocation can still point to the old block. Plot edges need not be chunk edges.
        if (housing(to.getWorld())) updateMode(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (housing(event.getTo().getWorld())) {
            Player player = event.getPlayer();
            var _ = kit.tasks().later(1, () -> updateMode(player));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        if (housing(event.getRespawnLocation().getWorld())) {
            Player player = event.getPlayer();
            var _ = kit.tasks().later(1, () -> updateMode(player));
        }
    }

    @EventHandler
    public void onPlotLoaded(PlotLoadedEvent event) {
        refreshModes(event.plot());
    }

    private void refreshModes(PlotInfo plot) {
        World world = kit.bukkitWorld(plot.world());
        if (world == null || !housing(world)) return;
        for (Player player : world.getPlayers()) {
            Location at = WorldKit.loc(player);
            if (plot.contains(plot.world(), at.getX(), at.getZ())) updateMode(player, at);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        GameMode mode = savedMode.remove(player.getUniqueId());
        if (mode != null && player.getGameMode() != GameMode.SPECTATOR) {
            player.setGameMode(mode);
        }
    }

    /**
     * Housing world: survival inside a plot the player may build in, otherwise adventure mode. The
     * original mode is restored on leaving.
     */
    private void updateMode(Player player) {
        if (player.isOnline()) updateMode(player, WorldKit.loc(player));
    }

    private void updateMode(Player player, Location at) {
        UUID uuid = player.getUniqueId();
        GameMode current = player.getGameMode();
        // Leave the camera and the saved mode alone while a cutscene owns spectator mode.
        if (current != GameMode.SURVIVAL && current != GameMode.ADVENTURE) return;
        if (!housing(at.getWorld())) {
            GameMode saved = savedMode.remove(uuid);
            if (saved != null) {
                player.setGameMode(saved);
            }
            return;
        }
        savedMode.putIfAbsent(uuid, current);
        Optional<PlotState> s = stateAt(at);
        GameMode wanted =
                s.isPresent()
                                && PlotPresence.allowed(player, s.get())
                                && can(player, s.get().info, PlotPermission.BUILD)
                        ? GameMode.SURVIVAL
                        : GameMode.ADVENTURE;
        if (current != wanted) {
            player.setGameMode(wanted);
        }
    }

    public int loadedCount() {
        return store.loadedCount();
    }
}
