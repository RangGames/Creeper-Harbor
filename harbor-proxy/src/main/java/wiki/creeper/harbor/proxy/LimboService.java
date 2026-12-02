package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.jspecify.annotations.Nullable;

/**
 * Limbo waiting server (proposed). When the lobby stops (restart, crash) or cannot be reached,
 * players are parked on a bare backend instead of being disconnected, see a waiting title, and are
 * sent back to the lobby automatically once it is up again.
 *
 * <p>"Up" means a fresh, accepting Harbor heartbeat from the lobby (Core is fully enabled). When
 * the proxy has never received a lobby heartbeat (e.g. Redis is down), a successful ping is enough.
 */
final class LimboService {

    private static final Duration PING_TIMEOUT = Duration.ofSeconds(2);

    /** Wait before retrying a player whose connection attempt to the lobby failed. */
    private static final Duration RETRY_AFTER = Duration.ofSeconds(5);

    private final ProxyServer proxy;
    private final ProxyConfig config;
    private final ProxyText text;
    private final ServerDirectory directory;
    private final MoveCoordinator mover;

    /** Players waiting in limbo and when they arrived. */
    private final Map<UUID, Instant> waiting = new ConcurrentHashMap<>();

    /** Players with a lobby connection attempt in flight (one at a time, no repeated requests). */
    private final Set<UUID> connecting = ConcurrentHashMap.newKeySet();

    /** Players whose last attempt failed, and when they may try again. */
    private final Map<UUID, Instant> retryAt = new ConcurrentHashMap<>();

    /**
     * When the lobby was last seen going down. Heartbeats received before this are from the old
     * process (they stay fresh for a while after it stops) and do not count as "up".
     */
    private volatile Instant lobbyDownAt = Instant.EPOCH;

    /** First time the lobby was seen up again during the current wait (null = still down). */
    private volatile @Nullable Instant lobbyUpSince;

    private final AtomicBoolean pinging = new AtomicBoolean();
    private volatile boolean pingOk;

    LimboService(
            ProxyServer proxy,
            ProxyConfig config,
            ProxyText text,
            ServerDirectory directory,
            MoveCoordinator mover) {
        this.proxy = proxy;
        this.config = config;
        this.text = text;
        this.directory = directory;
        this.mover = mover;
    }

    boolean enabled() {
        return config.limbo().enabled() && limboServer().isPresent();
    }

    boolean isLimbo(String server) {
        return config.limbo().enabled() && config.limbo().server().equals(server);
    }

    Optional<RegisteredServer> limboServer() {
        return proxy.getServer(config.limbo().server());
    }

    /** Whether this kick reason means the backend is shutting down (plain-text match). */
    boolean isShutdown(Component reason) {
        String plain = PlainTextComponentSerializer.plainText().serialize(reason).strip();
        for (String r : config.limbo().shutdownReasons()) {
            if (plain.equalsIgnoreCase(r.strip())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the lobby is known to be down: it sent heartbeats before but they stopped. Unknown
     * (never seen) counts as not down so the normal path is tried first.
     */
    boolean lobbyKnownDown() {
        return directory.get(config.lobby()).isPresent() && !directory.isAlive(config.lobby());
    }

    /**
     * Whether the lobby answers a ping right now (a refused local port fails at once; a stopping
     * server has already closed its listener).
     */
    CompletableFuture<Boolean> lobbyReachable() {
        Optional<RegisteredServer> lobby = proxy.getServer(config.lobby());
        return lobby.isEmpty() ? CompletableFuture.completedFuture(false) : reachable(lobby.get());
    }

    /** Whether a backend answers a ping (a crashed server does not). */
    CompletableFuture<Boolean> reachable(RegisteredServer server) {
        return server.ping()
                .orTimeout(PING_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .handle((ping, error) -> error == null);
    }

    /** The lobby stopped or refused connections: ignore its heartbeats from before now. */
    void lobbyWentDown() {
        lobbyDownAt = Instant.now();
        pingOk = false;
    }

    /** Marks the move to limbo as approved (backend-to-backend moves are refused otherwise). */
    RegisteredServer prepare(Player player) {
        RegisteredServer limbo = limboServer().orElseThrow();
        mover.approveFallback(player.getUniqueId(), limbo.getServerInfo().getName());
        return limbo;
    }

    /** Called when the player is connected to the limbo server. */
    void arrived(Player player) {
        var _ = waiting.putIfAbsent(player.getUniqueId(), Instant.now());
        player.showTitle(
                Title.title(
                        text.get("limbo.title"),
                        text.get("limbo.subtitle"),
                        Title.Times.times(
                                Duration.ofMillis(300), Duration.ofDays(1), Duration.ZERO)));
    }

    void left(UUID player) {
        var _ = waiting.remove(player);
        connecting.remove(player);
        var _ = retryAt.remove(player);
    }

    /** Every second: shows the waiting time and sends everyone back once the lobby is up. */
    void tick() {
        if (waiting.isEmpty()) {
            lobbyUpSince = null;
            return;
        }
        Instant now = Instant.now();
        boolean up = lobbyUp();
        if (!up) {
            lobbyUpSince = null;
        } else if (lobbyUpSince == null) {
            lobbyUpSince = now;
        }
        Instant since = lobbyUpSince;
        boolean send =
                since != null
                        && !Duration.between(since, now)
                                .minusSeconds(config.limbo().returnDelaySeconds())
                                .isNegative();
        Optional<RegisteredServer> lobby = proxy.getServer(config.lobby());
        waiting.forEach(
                (uuid, arrivedAt) -> {
                    Optional<Player> player = proxy.getPlayer(uuid);
                    if (player.isEmpty()) {
                        var _ = waiting.remove(uuid);
                        return;
                    }
                    Player p = player.get();
                    if (connecting.contains(uuid)) {
                        p.sendActionBar(text.get("limbo.returning"));
                        return;
                    }
                    Instant retry = retryAt.get(uuid);
                    if (send && lobby.isPresent() && (retry == null || now.isAfter(retry))) {
                        sendToLobby(p, lobby.get());
                        return;
                    }
                    long seconds = Duration.between(arrivedAt, now).toSeconds();
                    p.sendActionBar(
                            text.get(
                                    up ? "limbo.lobby_ready" : "limbo.waiting",
                                    Placeholder.unparsed("seconds", String.valueOf(seconds))));
                });
    }

    /**
     * One connection attempt; connect() (unlike fireAndForget) does not message the player, so
     * nothing is spammed. A failure waits {@link #RETRY_AFTER} before the next try.
     */
    private void sendToLobby(Player p, RegisteredServer lobby) {
        UUID uuid = p.getUniqueId();
        connecting.add(uuid);
        p.sendActionBar(text.get("limbo.returning"));
        mover.approveFallback(uuid, config.lobby());
        var _ =
                p.createConnectionRequest(lobby)
                        .connect()
                        .whenComplete(
                                (result, error) -> {
                                    connecting.remove(uuid);
                                    if (error != null || result == null || !result.isSuccessful()) {
                                        retryAt.put(uuid, Instant.now().plus(RETRY_AFTER));
                                    } else {
                                        var _ = retryAt.remove(uuid);
                                    }
                                });
    }

    private boolean lobbyUp() {
        Optional<ServerDirectory.Entry> entry = directory.get(config.lobby());
        if (entry.isPresent()) {
            // Only a heartbeat sent after the lobby went down proves the new process is ready
            return directory.isAlive(config.lobby())
                    && entry.get().receivedAt().isAfter(lobbyDownAt);
        }
        // No heartbeat ever seen (Redis down or proxy just started): fall back to a ping
        pingLobby();
        return pingOk;
    }

    private void pingLobby() {
        Optional<RegisteredServer> lobby = proxy.getServer(config.lobby());
        if (lobby.isEmpty() || !pinging.compareAndSet(false, true)) {
            return;
        }
        var _ =
                lobby.get()
                        .ping()
                        .orTimeout(PING_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                        .whenComplete(
                                (ping, error) -> {
                                    pingOk = error == null;
                                    pinging.set(false);
                                });
    }
}
