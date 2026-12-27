package wiki.creeper.harbor.core.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class PendingLoginsTest {
    private final PendingLogins<String> logins = new PendingLogins<>();
    private final UUID id = UUID.randomUUID();
    private final ArrayList<Runnable> tasks = new ArrayList<>();
    private final ArrayList<UUID> released = new ArrayList<>();

    @Test
    void renewalBeginsOnlyAfterClaimAndEndsOnJoinOrFailedLoad() {
        assertTrue(logins.reserve(id));
        assertTrue(logins.players().isEmpty());
        logins.claimed(id);
        assertTrue(logins.players().contains(id));
        logins.cancel(id);
        assertTrue(logins.players().isEmpty());
        assertTrue(logins.reserve(id));
        logins.claimed(id);
        logins.loaded(id, "joined", () -> true, 0);
        assertTrue(logins.players().contains(id));
        assertEquals("joined", logins.join(id));
        assertTrue(logins.players().isEmpty());
    }

    @Test
    void rejectedOrDisconnectedLoginReleasesOnceBeforeRetry() {
        AtomicBoolean connected = new AtomicBoolean(true);
        assertTrue(logins.reserve(id));
        assertFalse(logins.reserve(id));
        logins.claimed(id);
        logins.loaded(id, "first", connected::get, 0);
        connected.set(false);
        logins.cleanup(1, tasks::add, released::add);
        logins.cleanup(2, tasks::add, released::add);
        assertEquals(1, tasks.size());
        assertTrue(logins.isEmpty());
        assertNull(logins.join(id));
        assertFalse(logins.reserve(id));
        assertTrue(logins.players().contains(id));
        tasks.getFirst().run();
        assertTrue(logins.players().isEmpty());
        assertEquals(java.util.List.of(id), released);
        assertTrue(logins.reserve(id));
        logins.loaded(id, "second", () -> true, 3);
        assertEquals("second", logins.join(id));
    }

    @Test
    void slowPackAndJoinedSessionKeepTheirLock() {
        assertTrue(logins.reserve(id));
        logins.loaded(id, "state", () -> true, 0);
        logins.cleanup(PendingLogins.TIMEOUT - 1, tasks::add, released::add);
        assertFalse(logins.reserve(id));
        assertEquals("state", logins.join(id));
        logins.cleanup(PendingLogins.TIMEOUT, tasks::add, released::add);
        assertTrue(tasks.isEmpty());
    }

    @Test
    void failedLoadAllowsRetryAndTimeoutStillWorks() {
        assertTrue(logins.reserve(id));
        logins.cancel(id);
        assertTrue(logins.reserve(id));
        logins.loaded(id, "state", () -> true, 0);
        logins.cleanup(PendingLogins.TIMEOUT, Runnable::run, released::add);
        assertEquals(java.util.List.of(id), released);
        assertTrue(logins.reserve(id));
    }
}
