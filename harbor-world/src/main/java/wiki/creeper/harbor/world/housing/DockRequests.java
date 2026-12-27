package wiki.creeper.harbor.world.housing;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Keeps automatic story cameras out of a dock request, even between native screens. Main thread.
 */
final class DockRequests {
    // Native confirm callbacks live for five minutes. Closing the client may send no response.
    private static final long LIFETIME = Duration.ofMinutes(5).toNanos();

    private final LongSupplier clock;
    private final Map<UUID, Request> requests = new HashMap<>();

    DockRequests(LongSupplier clock) {
        this.clock = clock;
    }

    /** Only the latest request for this connection may advance the trip. */
    Request begin(UUID id) {
        var request = new Request(id);
        requests.put(id, request);
        return request;
    }

    boolean busy(UUID id) {
        var request = requests.get(id);
        if (request == null) return false;
        if (request.active()) return true;
        requests.remove(id);
        return false;
    }

    void leave(UUID id) {
        requests.remove(id);
    }

    final class Request {
        private final UUID id;
        private final long started = clock.getAsLong();

        private Request(UUID id) {
            this.id = id;
        }

        boolean finish() {
            return requests.remove(id, this) && active();
        }

        void cancel() {
            requests.remove(id, this);
        }

        boolean active() {
            return clock.getAsLong() - started < LIFETIME;
        }
    }
}
