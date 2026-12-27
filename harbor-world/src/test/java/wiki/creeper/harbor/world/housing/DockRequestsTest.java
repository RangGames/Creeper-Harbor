package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class DockRequestsTest {
    private final AtomicLong time = new AtomicLong();
    private final DockRequests requests = new DockRequests(time::get);
    private final UUID player = UUID.randomUUID();

    @Test
    void nativeConfirmationAndTripAreIndependentOfTheOpenInventory() {
        var answer = requests.begin(player);
        time.addAndGet(Duration.ofSeconds(80).toNanos());
        assertTrue(requests.busy(player));
        assertFalse(requests.busy(UUID.randomUUID()));
        assertTrue(answer.finish());
        var landed = requests.begin(player);
        assertFalse(answer.finish());
        assertTrue(requests.busy(player));
        assertTrue(landed.finish());
        assertFalse(requests.busy(player));
    }

    @Test
    void cancelledOrOverlappingTripsCannotCompleteNewerRequests() {
        var stale = requests.begin(player);
        var current = requests.begin(player);
        assertFalse(stale.finish());
        assertTrue(requests.busy(player));
        requests.leave(player);
        var next = requests.begin(player);
        assertFalse(current.finish());
        assertTrue(requests.busy(player));
        next.cancel();
        assertFalse(next.finish());
        assertFalse(requests.busy(player));
    }

    @Test
    void missingDialogResponseCannotBlockTheTutorialForever() {
        var answer = requests.begin(player);
        time.addAndGet(Duration.ofMinutes(5).toNanos());
        assertFalse(requests.busy(player));
        assertFalse(answer.finish());
    }
}
