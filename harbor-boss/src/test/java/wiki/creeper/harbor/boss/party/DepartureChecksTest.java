package wiki.creeper.harbor.boss.party;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DepartureChecksTest {
    @Test
    void lateLookupCannotReviveCancelledOrSupersededRequests() {
        var checks = new DepartureChecks();
        UUID id = UUID.randomUUID();
        var cancelled = checks.start(id);
        checks.cancel(id);
        assertFalse(checks.finish(id, cancelled));
        var older = checks.start(id);
        var current = checks.start(id);
        assertFalse(checks.finish(id, older));
        assertTrue(checks.finish(id, current));
        assertFalse(checks.finish(id, current));
    }

    @Test
    void bothListsRemainReachableWithOneSetOfArrows() {
        assertEquals(0, DepartureChecks.lastPage(0, 0));
        assertEquals(0, DepartureChecks.lastPage(21, 7));
        assertEquals(1, DepartureChecks.lastPage(1, 8));
        assertEquals(1, DepartureChecks.lastPage(22, 0));
        assertEquals(2, DepartureChecks.lastPage(22, 15));
    }
}
