package wiki.creeper.harbor.world.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.lettuce.core.SetArgs;
import java.util.UUID;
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

    private static final String KEY = "harbor:world:arrive:";
    private static final long TTL_SECONDS = 60;

    private final WorldKit kit;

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
        World destination = kit.bukkitWorld(to.world());
        if (reason.equals("housing")
                && destination != null
                && destination.equals(player.getWorld())) {
            var _ =
                    player.teleportAsync(
                            new Location(destination, to.x(), to.y(), to.z(), to.yaw(), 0),
                            PlayerTeleportEvent.TeleportCause.PLUGIN);
            return true;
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
            move(player, to, server, reason);
            return true;
        }
        var _ =
                kit.tasks()
                        .later(
                                wait,
                                () -> {
                                    if (player.isOnline()) {
                                        move(player, to, server, reason);
                                    }
                                });
        return true;
    }

    private void move(Player player, Destination to, @Nullable String server, String reason) {
        World world = kit.bukkitWorld(to.world());
        if (world != null) {
            var _ =
                    player.teleportAsync(
                                    new Location(world, to.x(), to.y(), to.z(), to.yaw(), 0),
                                    PlayerTeleportEvent.TeleportCause.PLUGIN)
                            .whenCompleteAsync(
                                    (ok, error) -> curtain().reveal(player), kit.tasks().main());
            return;
        }
        if (server == null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        JsonObject json = new JsonObject();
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
                                    if (error != null || result == null || !result.ok()) {
                                        kit.send(player, "world.route.failed");
                                        curtain().reveal(player);
                                        var _ =
                                                kit.tasks()
                                                        .async(
                                                                () ->
                                                                        kit.api()
                                                                                .redis()
                                                                                .sync()
                                                                                .del(KEY + uuid));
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
                                    String raw = kit.api().redis().sync().get(KEY + uuid);
                                    if (raw != null) {
                                        kit.api().redis().sync().del(KEY + uuid);
                                    }
                                    return raw;
                                })
                        .thenAcceptAsync(
                                raw -> {
                                    if (raw == null || !player.isOnline()) {
                                        return;
                                    }
                                    try {
                                        JsonObject json =
                                                JsonParser.parseString(raw).getAsJsonObject();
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
                                                player.teleportAsync(
                                                                target,
                                                                PlayerTeleportEvent.TeleportCause
                                                                        .PLUGIN)
                                                        .whenCompleteAsync(
                                                                (ok, error) ->
                                                                        curtain().reveal(player),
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
