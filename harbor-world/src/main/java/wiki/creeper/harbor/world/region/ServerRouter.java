package wiki.creeper.harbor.world.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.lettuce.core.SetArgs;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.relay.DockArrival;
import wiki.creeper.harbor.world.WorldKit;

/**
 * Travel between region servers (docs 20 8.1 'where to go'). If the destination world is on this
 * server it teleports; if it is on another server it writes the arrival position to Redis {@code
 * harbor:world:arrive:<uuid>} (60 seconds) and moves the player with Core ProxyBridge.requestMove.
 * The arrival server reads that key right after join and moves the player (Core has finished the
 * session handoff by then, so the data is already loaded). Redis I/O runs on virtual threads. Moves
 * go behind Core's screen curtain ({@code FxService.Curtain}): the cover starts here, the arrival
 * holds it until the arrival teleport is done and then sweeps it off (on the arrival server for a
 * server switch).
 */
public final class ServerRouter implements Listener {

    /** Destination (by content world name). */
    public record Destination(String world, double x, double y, double z, float yaw) {}

    private static final String KEY = DockArrival.PREFIX;
    private static final long TTL_SECONDS = 60;

    private final WorldKit kit;

    private volatile @Nullable Location dockWaiting;
    private java.util.function.BiFunction<
                    Player, Location, java.util.concurrent.CompletableFuture<Boolean>>
            prepareDock = (p, loc) -> java.util.concurrent.CompletableFuture.completedFuture(true);

    private java.util.function.BiConsumer<Player, DockArrival> lobbyDock = (p, arrival) -> {};

    private java.util.function.Consumer<Player> chooseDock = p -> {};

    public void docks(
            java.util.function.BiConsumer<Player, DockArrival> fromLobby,
            java.util.function.Consumer<Player> choose,
            @Nullable Location waiting,
            java.util.function.BiFunction<
                            Player, Location, java.util.concurrent.CompletableFuture<Boolean>>
                    prepare) {
        lobbyDock = fromLobby;
        chooseDock = choose;
        dockWaiting = waiting;
        prepareDock = prepare;
    }

    // Paper restores the last saved plot before PlayerJoinEvent unless the initial spawn is
    // overridden.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent event) {
        Location waiting = dockWaiting;
        if (waiting == null) return;
        UUID id = event.getConnection().getProfile().getId();
        if (id == null) return;
        try {
            if (kit.api().redis().sync().exists(KEY + id) > 0)
                event.setSpawnLocation(waiting.clone());
        } catch (RuntimeException e) {
            event.setSpawnLocation(waiting.clone());
            kit.log().warn("Dock arrival lookup failed", e);
        }
    }

    public ServerRouter(WorldKit kit) {
        this.kit = kit;
    }

    private FxService.Curtain curtain() {
        return kit.api().fx().curtain();
    }

    /**
     * Moves the player, behind a screen transition (wipe cover, then uncover on arrival) unless
     * this is login placement or a visit between docks in the same world.
     *
     * @param server server running the destination world (if null, it must be on this server)
     * @return true if the move started
     */
    public boolean send(Player player, Destination to, @Nullable String server, String reason) {
        return send(player, to, server, reason, _ -> {});
    }

    public boolean send(
            Player player,
            Destination to,
            @Nullable String server,
            String reason,
            java.util.function.Consumer<Boolean> done) {
        World destination = kit.bukkitWorld(to.world());
        if (reason.equals("housing")
                && destination != null
                && destination.equals(player.getWorld())) {
            return localMove(player, destination, to, reason, done, false);
        }
        boolean local = destination != null;
        if (!local
                && (server == null
                        || server.isBlank()
                        || server.equals(kit.api().infra().serverId()))) {
            kit.send(player, "world.route.unavailable");
            return false;
        }
        int wait = reason.equals("join") ? 0 : curtain().cover(player);
        if (wait <= 0) {
            move(player, to, server, reason, done);
            return true;
        }
        var _ =
                kit.tasks()
                        .later(
                                wait,
                                () -> {
                                    if (player.isOnline()) {
                                        move(player, to, server, reason, done);
                                    } else {
                                        done.accept(false);
                                    }
                                });
        return true;
    }

    private boolean localMove(
            Player player,
            World world,
            Destination to,
            String reason,
            java.util.function.Consumer<Boolean> done,
            boolean reveal) {
        Location target = new Location(world, to.x(), to.y(), to.z(), to.yaw(), 0);
        boolean dock = reason.equals("housing");
        CompletableFuture<Boolean> ready =
                dock ? prepareDock.apply(player, target) : CompletableFuture.completedFuture(true);
        var _ =
                ready.thenCompose(
                                allowed -> {
                                    if (!allowed || !player.isOnline())
                                        return CompletableFuture.completedFuture(false);
                                    return player.teleportAsync(
                                            target, PlayerTeleportEvent.TeleportCause.PLUGIN);
                                })
                        .whenCompleteAsync(
                                (ok, error) -> {
                                    boolean moved = error == null && Boolean.TRUE.equals(ok);
                                    if (!moved && dock && player.isOnline())
                                        kit.send(player, "world.route.failed");
                                    if (error != null)
                                        kit.log().warn("Local arrival failed", error);
                                    done.accept(moved);
                                    if (reveal) curtain().reveal(player);
                                },
                                kit.tasks().main());
        return !ready.isCompletedExceptionally() && ready.getNow(true);
    }

    private void move(
            Player player,
            Destination to,
            @Nullable String server,
            String reason,
            java.util.function.Consumer<Boolean> done) {
        World world = kit.bukkitWorld(to.world());
        if (world != null) {
            localMove(player, world, to, reason, done, true);
            return;
        }
        if (server == null) {
            done.accept(false);
            return;
        }
        UUID uuid = player.getUniqueId();
        JsonObject json = new JsonObject();
        json.addProperty("request", UUID.randomUUID().toString());
        if (reason.equals("dock_choice")) json.addProperty("dockChoice", true);
        json.addProperty("world", to.world());
        json.addProperty("x", to.x());
        json.addProperty("y", to.y());
        json.addProperty("z", to.z());
        json.addProperty("yaw", to.yaw());
        kit.send(player, "world.route.moving");
        var _ =
                kit.tasks()
                        .async(
                                () ->
                                        kit.api()
                                                .redis()
                                                .sync()
                                                .set(
                                                        KEY + uuid,
                                                        json.toString(),
                                                        SetArgs.Builder.ex(TTL_SECONDS)))
                        .thenComposeAsync(
                                v -> kit.api().proxy().requestMove(uuid, server, "world:" + reason),
                                kit.tasks().main())
                        .whenCompleteAsync(
                                (result, error) -> {
                                    boolean moved = error == null && result != null && result.ok();
                                    done.accept(moved);
                                    if (!moved) {
                                        kit.send(player, "world.route.failed");
                                        curtain().reveal(player);
                                        var _ =
                                                kit.tasks()
                                                        .async(
                                                                () ->
                                                                        kit.api()
                                                                                .redis()
                                                                                .sync()
                                                                                .eval(
                                                                                        "if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end",
                                                                                        io.lettuce
                                                                                                .core
                                                                                                .ScriptOutputType
                                                                                                .INTEGER,
                                                                                        new String
                                                                                                [] {
                                                                                            KEY
                                                                                                    + uuid
                                                                                        },
                                                                                        json
                                                                                                .toString()));
                                    }
                                },
                                kit.tasks().main());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        var _ =
                kit.tasks()
                        .supplyAsync(
                                () -> {
                                    return kit.api()
                                            .redis()
                                            .sync()
                                            .<String>eval(
                                                    "local v=redis.call('GET',KEYS[1]); if v then redis.call('DEL',KEYS[1]); end; return v",
                                                    io.lettuce.core.ScriptOutputType.VALUE,
                                                    new String[] {KEY + uuid});
                                })
                        .thenAcceptAsync(
                                raw -> {
                                    if (raw == null || !player.isOnline()) {
                                        return;
                                    }
                                    try {
                                        JsonObject json =
                                                JsonParser.parseString(raw).getAsJsonObject();
                                        if (json.has("dockChoice")) {
                                            // Keep the Play return point. Re-read ownership on the
                                            // host before opening the menu.
                                            curtain().reveal(player);
                                            if (dockWaiting != null
                                                    && player.hasPermission("harbor.world.housing"))
                                                chooseDock.accept(player);
                                            else kit.send(player, "world.route.failed");
                                            return;
                                        }
                                        if (json.has("dockHome")) {
                                            if (dockWaiting != null) {
                                                DockArrival.read(json, kit.api().infra().serverId())
                                                        .ifPresent(
                                                                arrival ->
                                                                        lobbyDock.accept(
                                                                                player, arrival));
                                            }
                                            return;
                                        }
                                        World world =
                                                kit.bukkitWorld(json.get("world").getAsString());
                                        if (world == null) {
                                            return;
                                        }
                                        Location target =
                                                new Location(
                                                        world,
                                                        json.get("x").getAsDouble(),
                                                        json.get("y").getAsDouble(),
                                                        json.get("z").getAsDouble(),
                                                        json.get("yaw").getAsFloat(),
                                                        0);
                                        curtain().hold(player);
                                        var _ =
                                                prepareDock
                                                        .apply(player, target)
                                                        .thenComposeAsync(
                                                                ready -> {
                                                                    if (!ready
                                                                            || !player.isOnline())
                                                                        return java.util.concurrent
                                                                                .CompletableFuture
                                                                                .completedFuture(
                                                                                        false);
                                                                    return player.teleportAsync(
                                                                            target,
                                                                            PlayerTeleportEvent
                                                                                    .TeleportCause
                                                                                    .PLUGIN);
                                                                },
                                                                kit.tasks().main())
                                                        .whenCompleteAsync(
                                                                (ok, error) -> {
                                                                    if (error != null)
                                                                        kit.log()
                                                                                .warn(
                                                                                        "Arrival failed",
                                                                                        error);
                                                                    if (!player.isOnline()) return;
                                                                    if (!Boolean.TRUE.equals(ok))
                                                                        kit.send(
                                                                                player,
                                                                                "world.route.failed");
                                                                    curtain().reveal(player);
                                                                },
                                                                kit.tasks().main());
                                    } catch (RuntimeException e) {
                                        curtain().reveal(player);
                                        kit.log().warn("도착 위치를 읽지 못했습니다: {}", String.valueOf(e));
                                    }
                                },
                                kit.tasks().main())
                        .exceptionally(
                                e -> {
                                    kit.log().warn("도착 위치 조회 실패: {}", String.valueOf(e));
                                    return null;
                                });
    }
}
