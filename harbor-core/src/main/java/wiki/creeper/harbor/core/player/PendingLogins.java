package wiki.creeper.harbor.core.player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.consent.ConsentGate;
import wiki.creeper.harbor.core.pack.ResourcePacks;

/** Reserves each UUID from pre-login through join or completion of the asynchronous release. */
final class PendingLogins<T> {
    // Allow the full configuration phase plus the existing 30-second grace period.
    static final long TIMEOUT =
            TimeUnit.SECONDS.toNanos(
                    ConsentGate.TIMEOUT_SECONDS + ResourcePacks.CONFIGURE_TIMEOUT_SECONDS + 30);

    private record Entry<T>(T state, BooleanSupplier connected, long created) {}

    private final Set<UUID> reserved = ConcurrentHashMap.newKeySet();
    // A local reservation alone is not proof of Redis ownership. Cover the slow load as well
    // as configuration, but only after the successful claim and until join or async release.
    private final Set<UUID> claimed = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Entry<T>> waiting = new ConcurrentHashMap<>();

    boolean reserve(UUID uuid) {
        return reserved.add(uuid);
    }

    void claimed(UUID uuid) {
        claimed.add(uuid);
    }

    void cancel(UUID uuid) {
        claimed.remove(uuid);
        reserved.remove(uuid);
    }

    void loaded(UUID uuid, T state, BooleanSupplier connected, long now) {
        waiting.put(uuid, new Entry<>(state, connected, now));
    }

    boolean isEmpty() {
        return waiting.isEmpty();
    }

    Set<UUID> players() {
        return claimed;
    }

    // Called on the main thread after QuitTracker has marked the player online.
    @Nullable T join(UUID uuid) {
        Entry<T> entry = waiting.remove(uuid);
        if (entry == null) {
            return null;
        }
        cancel(uuid);
        return entry.state();
    }

    // Check the actual login connection, including while Paper is downloading resource packs.
    void cleanup(long now, Executor executor, Consumer<UUID> release) {
        waiting.forEach(
                (uuid, entry) -> {
                    if (now - entry.created() < TIMEOUT && entry.connected().getAsBoolean()) {
                        return;
                    }
                    if (waiting.remove(uuid, entry)) {
                        // The lock value only identifies the server. A new claim must wait for this
                        // release.
                        executor.execute(
                                () -> {
                                    try {
                                        release.accept(uuid);
                                    } finally {
                                        cancel(uuid);
                                    }
                                });
                    }
                });
    }
}
