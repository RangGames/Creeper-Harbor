package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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

    private final ProxyServer proxy;
    private final ProxyConfig config;
    private final ProxyText text;
    private final ServerDirectory directory;
    private final MoveCoordinator mover;

    /** Players waiting in limbo and when they arrived. */
    private final Map<UUID, Instant> waiting = new ConcurrentHashMap<>();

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
                    if (send && lobby.isPresent()) {
                        p.sendActionBar(text.get("limbo.returning"));
                        mover.approveFallback(uuid, config.lobby());
                        p.createConnectionRequest(lobby.get()).fireAndForget();
                        return;
                    }
                    long seconds = Duration.between(arrivedAt, now).toSeconds();
                    p.sendActionBar(
                            text.get(
                                    up ? "limbo.lobby_ready" : "limbo.waiting",
                                    Placeholder.unparsed("seconds", String.valueOf(seconds))));
                });
    }

    private boolean lobbyUp() {
        if (directory.get(config.lobby()).isPresent()) {
            return directory.isAlive(config.lobby());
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
