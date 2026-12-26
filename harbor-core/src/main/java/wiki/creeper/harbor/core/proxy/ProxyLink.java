package wiki.creeper.harbor.core.proxy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.DepartRequest;
import wiki.creeper.harbor.common.proxy.ProxyMessages.InstanceRequest;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceAction;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceRequest;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceResult;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MoveRequest;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MoveResult;
import wiki.creeper.harbor.common.proxy.ProxyMessages.ServerHeartbeat;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.ProxyBridge;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Proxy link: transfer requests (ProxyBridge) and a heartbeat every 5 seconds. Moves go behind the
 * screen curtain ({@link FxService.Curtain}): the request is sent once the screen is covered, and a
 * failed move sweeps the cover off again.
 */
public final class ProxyLink implements ProxyBridge {

    private static final long HEARTBEAT_TICKS = 5 * 20L;

    /**
     * Transfer request response timeout. Kept longer than the proxy's handoff timeout (5 seconds).
     */
    private static final Duration MOVE_TIMEOUT = Duration.ofSeconds(10);

    private final InfraConfig infra;
    private final MessageBus bus;
    private final Tasks tasks;
    private final BooleanSupplier accepting;
    private final Supplier<FxService.Curtain> curtain;
    private final Map<String, CompletableFuture<MoveResult>> pending = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<MaintenanceResult>> maintenancePending =
            new ConcurrentHashMap<>();

    private final TransferWindow window;

    public ProxyLink(
            TransferWindow window,
            InfraConfig infra,
            MessageBus bus,
            Tasks tasks,
            BooleanSupplier accepting,
            Supplier<FxService.Curtain> curtain) {
        this.window = window;
        this.infra = infra;
        this.bus = bus;
        this.tasks = tasks;
        this.accepting = accepting;
        this.curtain = curtain;
    }

    public void start() {
        // An explicit retry after the backend denied departure must not be swallowed by debounce.
        bus.subscribe(
                ProxyMessages.toServer(infra.serverId(), ProxyMessages.TransferPrepare.class),
                envelope -> {
                    var msg = envelope.payload();
                    tasks.main().execute(() -> window.preparing(msg.player(), msg.requestId()));
                });
        bus.subscribe(
                ProxyMessages.toServer(infra.serverId(), ProxyMessages.TransferAbort.class),
                envelope -> {
                    var msg = envelope.payload();
                    tasks.main().execute(() -> window.aborted(msg.player(), msg.requestId()));
                });
        bus.subscribe(
                ProxyMessages.toServer(infra.serverId(), MoveResult.class),
                envelope -> {
                    MoveResult result = envelope.payload();
                    CompletableFuture<MoveResult> future = pending.remove(result.requestId());
                    if (future != null) {
                        tasks.main().execute(() -> future.complete(result));
                    }
                });
        bus.subscribe(
                ProxyMessages.toServer(infra.serverId(), MaintenanceResult.class),
                envelope -> {
                    MaintenanceResult result = envelope.payload();
                    CompletableFuture<MaintenanceResult> future =
                            maintenancePending.remove(result.requestId());
                    if (future != null) {
                        tasks.main().execute(() -> future.complete(result));
                    }
                });
        var _ = tasks.timer(HEARTBEAT_TICKS, HEARTBEAT_TICKS, this::heartbeat);
    }

    @Override
    public CompletableFuture<MoveResult> requestMove(
            UUID player, String destination, String reason) {
        String requestId = UUID.randomUUID().toString();
        CompletableFuture<MoveResult> future = track(requestId, player);
        List<UUID> movers = List.of(player);
        var _ =
                covered(movers)
                        .thenRun(
                                () ->
                                        bus.publish(
                                                ProxyMessages.toProxy(MoveRequest.class),
                                                new MoveRequest(
                                                        requestId,
                                                        player,
                                                        infra.serverId(),
                                                        destination,
                                                        reason)));
        return revealOnFailure(future, movers);
    }

    @Override
    public CompletableFuture<MoveResult> requestLobby(UUID player, String reason) {
        return requestMove(player, infra.lobbyServer(), reason);
    }

    @Override
    public void requestDepart(UUID player) {
        tasks.main()
                .execute(
                        () -> {
                            Player online = Bukkit.getPlayer(player);
                            if (online != null)
                                window.travel(
                                        online,
                                        () ->
                                                bus.publish(
                                                        ProxyMessages.toProxy(DepartRequest.class),
                                                        new DepartRequest(
                                                                player, infra.serverId())));
                        });
    }

    @Override
    public CompletableFuture<MoveResult> requestInstance(
            List<UUID> party, String assignedServer, String requestId) {
        if (party.isEmpty()) {
            throw new IllegalArgumentException("파티가 비었습니다");
        }
        if (requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        CompletableFuture<MoveResult> future = track(requestId, party.getFirst());
        List<UUID> movers = List.copyOf(party);
        String id = requestId;
        var _ =
                covered(movers)
                        .thenRun(
                                () ->
                                        bus.publish(
                                                ProxyMessages.toProxy(InstanceRequest.class),
                                                new InstanceRequest(
                                                        id,
                                                        movers,
                                                        assignedServer,
                                                        infra.serverId())));
        return revealOnFailure(future, movers);
    }

    @Override
    public CompletableFuture<MaintenanceResult> maintenance(
            MaintenanceAction action,
            int minutes,
            String reason,
            List<UUID> bypass,
            @Nullable UUID actor,
            String actorName) {
        String requestId = UUID.randomUUID().toString();
        CompletableFuture<MaintenanceResult> future = new CompletableFuture<>();
        maintenancePending.put(requestId, future);
        var _ =
                tasks.later(
                        MOVE_TIMEOUT.toSeconds() * 20,
                        () -> {
                            CompletableFuture<MaintenanceResult> timedOut =
                                    maintenancePending.remove(requestId);
                            if (timedOut != null) {
                                timedOut.complete(
                                        new MaintenanceResult(
                                                requestId, false, "timeout", false, "", 0,
                                                List.of()));
                            }
                        });
        MaintenanceRequest request =
                new MaintenanceRequest(
                        requestId,
                        infra.serverId(),
                        actor,
                        actorName,
                        action,
                        minutes,
                        reason,
                        List.copyOf(bypass));
        var _ =
                tasks.async(
                        () ->
                                bus.publish(
                                        ProxyMessages.toProxy(MaintenanceRequest.class), request));
        return future;
    }

    /**
     * Covers the movers' screens (main thread) and completes once they are covered: at once for
     * players who do not see the curtain or are covered already.
     */
    private CompletableFuture<Void> covered(List<UUID> movers) {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        tasks.main()
                .execute(
                        () -> {
                            int wait = 0;
                            for (UUID uuid : movers) {
                                Player p = Bukkit.getPlayer(uuid);
                                if (p != null) {
                                    wait = Math.max(wait, curtain.get().cover(p));
                                }
                            }
                            if (wait <= 0) {
                                ready.complete(null);
                            } else {
                                var _ = tasks.later(wait, () -> ready.complete(null));
                            }
                        });
        return ready;
    }

    /** Sweeps the cover off the movers still here when the move failed. */
    private CompletableFuture<MoveResult> revealOnFailure(
            CompletableFuture<MoveResult> future, List<UUID> movers) {
        var _ =
                future.thenAcceptAsync(
                        result -> {
                            if (result.ok()) {
                                return;
                            }
                            for (UUID uuid : movers) {
                                Player p = Bukkit.getPlayer(uuid);
                                if (p != null) {
                                    curtain.get().reveal(p);
                                }
                            }
                        },
                        tasks.main());
        return future;
    }

    private CompletableFuture<MoveResult> track(String requestId, UUID player) {
        CompletableFuture<MoveResult> future = new CompletableFuture<>();
        pending.put(requestId, future);
        var _ =
                tasks.later(
                        MOVE_TIMEOUT.toSeconds() * 20,
                        () -> {
                            CompletableFuture<MoveResult> timedOut = pending.remove(requestId);
                            if (timedOut != null) {
                                timedOut.complete(
                                        new MoveResult(requestId, player, false, "timeout"));
                            }
                        });
        return future;
    }

    private void heartbeat() {
        ServerHeartbeat beat =
                new ServerHeartbeat(
                        infra.serverId(),
                        infra.role().key(),
                        Bukkit.getOnlinePlayers().size(),
                        Bukkit.getMaxPlayers(),
                        Bukkit.getTPS()[0],
                        accepting.getAsBoolean());
        var _ = tasks.async(() -> bus.publish(ProxyMessages.HEARTBEATS, beat));
    }
}
