package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import java.util.IdentityHashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.NetworkJoin;
import wiki.creeper.harbor.common.proxy.ProxyMessages.NetworkQuit;
import wiki.creeper.harbor.common.redis.MessageBus;

/**
 * Announce exactly one successful, consented entry. Limbo and configuration refusals are silent.
 */
public final class NetworkPresence {
    private final MessageBus bus;
    private final JoinLog joinLog;
    private final AltDetector alts;
    private final LimboService limbo;
    // A denied second login can disconnect with the same UUID as the live session.
    private final IdentityHashMap<Player, Session> sessions = new IdentityHashMap<>();

    NetworkPresence(MessageBus bus, JoinLog joinLog, AltDetector alts, LimboService limbo) {
        this.bus = bus;
        this.joinLog = joinLog;
        this.alts = alts;
        this.limbo = limbo;
    }

    /** The row future belongs to one connection, even across server changes. */
    static final class Session {
        final CompletableFuture<Long> row;
        private boolean announced;
        private boolean left;

        Session(CompletableFuture<Long> row) {
            this.row = row;
        }

        boolean entered(long id) {
            if (left || announced || id <= 0) return false;
            announced = true;
            return true;
        }

        boolean leave() {
            if (left) return false;
            left = true;
            return announced;
        }
    }

    @Subscribe
    public synchronized void onPostConnect(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        String server =
                player.getCurrentServer()
                        .map(ServerConnection::getServerInfo)
                        .map(i -> i.getName())
                        .orElse("");
        if (!player.isActive()
                || server.isEmpty()
                || limbo.isLimbo(server)
                || sessions.containsKey(player)) return;
        String name = player.getUsername();
        String hash = joinLog.ipHash(player.getRemoteAddress().getAddress());
        Session session =
                new Session(
                        joinLog.joined(
                                id,
                                name,
                                hash,
                                player.getProtocolVersion().getProtocol(),
                                player.getClientBrand(),
                                server));
        sessions.put(player, session);
        var _ =
                session.row.thenAccept(
                        row -> {
                            synchronized (this) {
                                if (row <= 0) sessions.remove(player, session);
                                if (!session.entered(row)) return;
                                bus.publish(ProxyMessages.NETWORK_JOINS, new NetworkJoin(id, name));
                            }
                            var _ = alts.observe(id, name, hash);
                        });
    }

    @Subscribe
    public synchronized void onDisconnect(DisconnectEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Session session = sessions.remove(player);
        joinLog.left(id, session == null ? null : session.row);
        if (session == null || !session.leave()) return;
        String server =
                player.getCurrentServer()
                        .map(ServerConnection::getServerInfo)
                        .map(i -> i.getName())
                        .orElse("");
        bus.publish(ProxyMessages.NETWORK_QUITS, new NetworkQuit(id, player.getUsername(), server));
    }
}
