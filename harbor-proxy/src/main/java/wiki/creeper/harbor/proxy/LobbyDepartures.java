package wiki.creeper.harbor.proxy;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** Join the lobby connection and resource pack signals in either order, once per player session. */
final class LobbyDepartures<P> {
    record Ticket<P>(P player, CompletableFuture<Boolean> loaded) {}

    private final Map<UUID, Ticket<P>> pending = new ConcurrentHashMap<>();

    @Nullable Ticket<P> begin(UUID id, P player) {
        var ticket = new Ticket<>(player, new CompletableFuture<Boolean>());
        return pending.putIfAbsent(id, ticket) == null ? ticket : null;
    }

    boolean pending(UUID id) {
        return pending.containsKey(id);
    }

    /** True if this pack result belongs to an explicit departure. */
    boolean applied(UUID id, boolean loaded) {
        var ticket = pending.get(id);
        if (ticket == null) return false;
        var _ = ticket.loaded().complete(loaded);
        return true;
    }

    void arrived(UUID id, Ticket<P> ticket, Consumer<P> admit) {
        var _ =
                ticket.loaded()
                        .completeOnTimeout(false, 2, TimeUnit.MINUTES)
                        .thenAccept(
                                ok -> {
                                    if (pending.remove(id, ticket) && ok)
                                        admit.accept(ticket.player());
                                });
    }

    void cancel(UUID id, Ticket<P> ticket) {
        if (pending.remove(id, ticket)) ticket.loaded().complete(false);
    }

    void remove(UUID id) {
        var ticket = pending.remove(id);
        if (ticket != null) ticket.loaded().complete(false);
    }
}
