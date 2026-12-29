package wiki.creeper.harbor.social.play;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TableSeatsTest {
    private final UUID host = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Test
    void guestsCannotOverdrawOrClaimTwice() {
        var seats = new TableSeats(host, null, 300, 2);
        assertFalse(seats.begin(host, 0));
        assertTrue(seats.begin(first, 1));
        assertFalse(seats.begin(first, 1));
        assertFalse(seats.begin(second, 1));
        seats.finish(first, true);
        assertFalse(seats.begin(first, 1));
        assertTrue(seats.begin(second, 2));
        seats.finish(second, true);
        assertEquals(0, seats.remaining());
        assertFalse(seats.begin(UUID.randomUUID(), 3));
    }

    @Test
    void cancelledConsumptionRestoresPrivateSeatWithoutExtendingIt() {
        var seats = new TableSeats(host, first, 10, 5);
        assertEquals(1, seats.remaining());
        assertFalse(seats.begin(second, 1));
        assertTrue(seats.begin(first, 8));
        seats.finish(first, false);
        assertEquals(1, seats.remaining());
        assertTrue(seats.available(first, 9));
        assertFalse(seats.begin(first, 10));
    }

    @Test
    void reopeningOrReplacingATableNeverReusesItsTicket() {
        var firstOffer = new TableSeats(host, first, 2100, 2);
        assertEquals(3, firstOffer.seconds(0));
        assertEquals(1, firstOffer.seconds(2099));
        assertEquals(0, firstOffer.seconds(2100));
        var oldClick = firstOffer.ticket();
        assertTrue(firstOffer.matches(oldClick));
        assertFalse(firstOffer.available(first, 2100));
        var replacement = new TableSeats(host, first, 4200, 2);
        assertTrue(replacement.available(first, 2200));
        assertFalse(replacement.matches(oldClick));
        assertTrue(replacement.matches(replacement.ticket()));
        assertFalse(replacement.available(second, 2200));
    }
}
