package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LobbyDeparturesTest {
    private final UUID id = UUID.randomUUID();
    private final LobbyDepartures<String> departures = new LobbyDepartures<>();
    private final List<String> admitted = new ArrayList<>();

    @Test
    void packMayLoadBeforeTheLobbyConnectionCompletes() {
        var ticket = Objects.requireNonNull(departures.begin(id, "a"));
        assertNull(departures.begin(id, "a"));
        assertTrue(departures.applied(id, true));
        assertTrue(departures.applied(id, true));
        assertTrue(admitted.isEmpty());
        departures.arrived(id, ticket, admitted::add);
        departures.arrived(id, ticket, admitted::add);
        assertEquals(List.of("a"), admitted);
        assertFalse(departures.pending(id));
    }

    @Test
    void lobbyAdmissionWaitsForTheResourcePack() {
        var ticket = Objects.requireNonNull(departures.begin(id, "a"));
        departures.arrived(id, ticket, admitted::add);
        assertTrue(departures.pending(id));
        assertTrue(admitted.isEmpty());
        assertTrue(departures.applied(id, true));
        assertFalse(departures.applied(id, true));
        assertEquals(List.of("a"), admitted);
    }

    @Test
    void cancelledOrDeclinedRequestsDoNotAdmitOrBlockAnotherSession() {
        var ticket = Objects.requireNonNull(departures.begin(id, "a"));
        departures.arrived(id, ticket, admitted::add);
        assertTrue(departures.applied(id, false));
        assertFalse(departures.pending(id));
        var next = Objects.requireNonNull(departures.begin(id, "b"));
        departures.cancel(id, next);
        departures.arrived(id, next, admitted::add);
        assertFalse(departures.pending(id));
        assertTrue(admitted.isEmpty());
    }

    @Test
    void lateResultsDoNotConsumeNewSessionAfterDisconnectOrExplicitStay() {
        var old = Objects.requireNonNull(departures.begin(id, "a"));
        assertTrue(departures.applied(id, true));
        departures.remove(id);
        var current = Objects.requireNonNull(departures.begin(id, "b"));
        departures.arrived(id, old, admitted::add);
        departures.cancel(id, old);
        assertTrue(departures.pending(id));
        departures.arrived(id, current, admitted::add);
        assertTrue(admitted.isEmpty());
        assertTrue(departures.applied(id, true));
        assertEquals(List.of("b"), admitted);
    }
}
