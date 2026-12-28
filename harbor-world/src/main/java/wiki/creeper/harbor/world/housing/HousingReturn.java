package wiki.creeper.harbor.world.housing;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.lettuce.core.SetArgs;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.relay.DockArrival;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.ServerRouter;

/** Keep the source of a dock trip across visits. Only shared hosts fall back to the plaza. */
final class HousingReturn {

    private static final String KEY = "harbor:housing:return:";
    private static final long TTL_SECONDS = 24 * 60 * 60;

    record Point(String server, ServerRouter.Destination to) {}

    private final WorldKit kit;
    private final ServerRouter router;

    HousingReturn(WorldKit kit, ServerRouter router) {
        this.kit = kit;
        this.router = router;
    }

    ServerRouter.Destination entry(PlotInfo plot) {
        if (plot.contains(plot.world(), plot.spawnX(), plot.spawnZ())) {
            return new ServerRouter.Destination(
                    plot.world(), plot.spawnX(), plot.spawnY(), plot.spawnZ(), plot.spawnYaw());
        }
        return new ServerRouter.Destination(
                plot.world(),
                (plot.minX() + plot.maxX() + 1) / 2.0,
                kit.balance().housingFloorY() + 1,
                (plot.minZ() + plot.maxZ() + 1) / 2.0 + 12.5,
                180);
    }

    /** Remembers where the player is now (call before sending them into housing, main thread). */
    void remember(Player player) {
        forget(player.getUniqueId());
        Location at = WorldKit.loc(player);
        JsonObject json = new JsonObject();
        json.addProperty("server", kit.api().infra().serverId());
        json.addProperty("world", kit.worldId(at));
        json.addProperty("x", at.getX());
        json.addProperty("y", at.getY());
        json.addProperty("z", at.getZ());
        json.addProperty("yaw", at.getYaw());
        String key = KEY + player.getUniqueId();
        var _ =
                kit.tasks()
                        .async(
                                () ->
                                        kit.api()
                                                .redis()
                                                .sync()
                                                .set(
                                                        key,
                                                        json.toString(),
                                                        SetArgs.Builder.ex(TTL_SECONDS)))
                        .exceptionally(
                                e -> {
                                    kit.log().warn("부두 돌아갈 위치 저장 실패: {}", String.valueOf(e));
                                    return null;
                                });
    }

    private static final String LOBBY = "lobby";

    // Main thread only. A slow Redis write or expired marker must not resurrect an old Play trip.
    private final Set<UUID> lobbyTrips = new HashSet<>();

    void forget(UUID id) {
        lobbyTrips.remove(id);
    }

    // Only replace an earlier Play return point once the direct trip actually reached Island.
    void fromLobby(Player player, DockArrival arrival) {
        lobbyTrips.add(player.getUniqueId());
        if (!player.hasPermission(arrival.isFleet() ? "harbor.social" : "harbor.world.housing")) {
            toLobby(player);
            return;
        }
        String key = KEY + player.getUniqueId();
        var _ =
                kit.tasks()
                        .supplyAsync(
                                () ->
                                        kit.api()
                                                .redis()
                                                .sync()
                                                .set(key, LOBBY, SetArgs.Builder.ex(TTL_SECONDS)))
                        .whenCompleteAsync(
                                (saved, error) -> {
                                    if (!player.isOnline()) return;
                                    if (error != null
                                            || !"OK".equals(saved)
                                            || !player.performCommand(arrival.command())) {
                                        kit.send(player, "world.route.failed");
                                        toLobby(player);
                                    }
                                },
                                kit.tasks().main());
    }

    private void toLobby(Player player) {
        var _ =
                kit.api()
                        .proxy()
                        .requestLobby(player.getUniqueId(), "housing_leave")
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (player.isOnline()
                                            && (error != null || result == null || !result.ok()))
                                        kit.send(player, "world.route.failed");
                                },
                                kit.tasks().main());
    }

    /** Sends the player back (main thread). */
    void leave(Player player) {
        if (lobbyTrips.contains(player.getUniqueId())) {
            toLobby(player);
            return;
        }
        String key = KEY + player.getUniqueId();
        var _ =
                kit.tasks()
                        .supplyAsync(() -> Optional.ofNullable(kit.api().redis().sync().get(key)))
                        .exceptionally(
                                e -> {
                                    kit.log().warn("부두 돌아갈 위치 조회 실패: {}", String.valueOf(e));
                                    return Optional.empty();
                                })
                        .thenAcceptAsync(
                                raw -> {
                                    if (!player.isOnline()) {
                                        return;
                                    }
                                    if (lobbyTrips.contains(player.getUniqueId())
                                            || raw.filter(LOBBY::equals).isPresent()) {
                                        toLobby(player);
                                        return;
                                    }
                                    Point point = destination(raw);
                                    if (point == null) {
                                        if (dedicated()) toLobby(player);
                                        else kit.send(player, "world.route.unavailable");
                                        return;
                                    }
                                    router.send(
                                            player, point.to(), point.server(), "housing_leave");
                                },
                                kit.tasks().main());
    }

    boolean dedicated() {
        String here = kit.api().infra().serverId();
        return here.equals(kit.balance().b().string("world.housing.server").orElse(""))
                && !here.equals(
                        kit.balance().b().string("world.housing.return_server").orElse("play"));
    }

    @Nullable Point destination(Optional<String> raw) {
        String here = kit.api().infra().serverId();
        boolean dedicated = dedicated();
        Point point = remembered(raw, here, kit.balance().housingWorld(), dedicated);
        if (dedicated) return point;
        if (point != null
                && (!point.server().equals(here) || kit.bukkitWorld(point.to().world()) != null))
            return point;
        var plaza = kit.index().regions().stream().findFirst().orElse(null);
        if (plaza == null) return null;
        var server = plaza.ext().server();
        if (server == null || server.isBlank())
            server = kit.balance().b().string("world.housing.return_server").orElse("play");
        return new Point(server, RegionManager.spawnOf(plaza));
    }

    static @Nullable Point remembered(
            Optional<String> value, String here, String housingWorld, boolean dedicated) {
        if (value.isEmpty() || LOBBY.equals(value.get())) return null;
        String raw = value.get();

        try {
            JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
            Point point =
                    new Point(
                            json.get("server").getAsString(),
                            new ServerRouter.Destination(
                                    json.get("world").getAsString(),
                                    json.get("x").getAsDouble(),
                                    json.get("y").getAsDouble(),
                                    json.get("z").getAsDouble(),
                                    json.get("yaw").getAsFloat()));
            var to = point.to();
            if (point.server().isBlank()
                    || point.server().equals(LOBBY)
                    || (dedicated && point.server().equals(here))
                    || to.world().isBlank()
                    || to.world().equals(housingWorld)
                    || to.world().equals("island_port")
                    || !Double.isFinite(to.x())
                    || !Double.isFinite(to.y())
                    || !Double.isFinite(to.z())
                    || !Float.isFinite(to.yaw())) return null;
            return point;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
