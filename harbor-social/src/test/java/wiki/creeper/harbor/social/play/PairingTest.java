package wiki.creeper.harbor.social.play;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class PairingTest {
    private final Pairing pairs = new Pairing();
    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    @Test
    void consentAndReplay() {
        assertNull(pairs.invite(a, a, 0));
        var ticket = Objects.requireNonNull(pairs.invite(a, b, 100)).ticket().toString();
        assertNull(pairs.invite(c, b, 100));
        assertFalse(pairs.answer(c, ticket, true, 200));
        assertTrue(pairs.answer(b, ticket, true, 200));
        assertFalse(pairs.answer(b, ticket, true, 300));
        assertEquals(b, pairs.partner(a));
        assertTrue(pairs.catches(a, "A", 300).isEmpty());
        assertEquals(
                List.of(new Pairing.Catch(a, "A"), new Pairing.Catch(b, "B")),
                pairs.catches(b, "B", 400));
        assertEquals(List.of(new Pairing.Catch(b, "B")), pairs.catches(b, "B", 401));
        assertTrue(pairs.catches(a, "A", 90401).isEmpty());
        assertEquals(Pairing.Greeting.WAIT, pairs.greet(a, 1000));
        assertEquals(Pairing.Greeting.COOLDOWN, pairs.greet(a, 2000));
        assertEquals(Pairing.Greeting.RETURN, pairs.greet(b, 2000));
        pairs.clear(a);
        assertNull(pairs.partner(b));
        assertFalse(pairs.busy(a));
    }

    @Test
    void expirationAndMatching() {
        var ticket = Objects.requireNonNull(pairs.invite(a, b, 0)).ticket().toString();
        assertFalse(pairs.answer(b, ticket, true, 30000));
        pairs.enqueue(a, 31000);
        pairs.enqueue(b, 31000);
        assertNull(pairs.match(a, 32000, (x, y) -> false));
        pairs.enqueue(c, 33000);
        assertEquals(c, pairs.match(a, 34000, (x, y) -> y.equals(c)));
        assertEquals(a, pairs.partner(c));
        pairs.expire(151000);
        assertFalse(pairs.busy(b));
    }

    @Test
    void reopenedInboxUsesTheOriginalTicketAndExpiry() {
        var request = Objects.requireNonNull(pairs.invite(a, b, 5000));
        var sent = pairs.session(a, 5100);
        var received = pairs.session(b, 5100);
        assertEquals(Pairing.Kind.SENT, sent.kind());
        assertEquals(Pairing.Kind.RECEIVED, received.kind());
        assertEquals(b, sent.peer());
        assertEquals(a, received.peer());
        assertEquals(request.ticket(), sent.ticket());
        assertEquals(request.ticket(), received.ticket());
        assertEquals(30, received.seconds(5100));
        assertEquals(received, pairs.session(b, 34999));
        assertEquals(1, received.seconds(34999));
        assertEquals(0, received.seconds(35000));
        assertEquals(Pairing.Kind.IDLE, pairs.session(b, 35000).kind());
        assertEquals(Pairing.Kind.IDLE, pairs.session(a, 35000).kind());
        assertFalse(pairs.answer(b, received.ticket().toString(), true, 35000));
    }

    @Test
    void oldControlsCannotCancelAReplacementOrSeparateARematchedPair() {
        pairs.invite(a, b, 0);
        var original = pairs.session(a, 1);
        pairs.clear(a);
        pairs.invite(a, b, 2);
        var replacement = pairs.session(a, 3);
        assertNotEquals(original, replacement);
        assertFalse(pairs.answer(b, original.ticket().toString(), true, 4));
        assertTrue(pairs.answer(b, replacement.ticket().toString(), true, 5));
        var matched = pairs.session(a, 6);
        assertEquals(Pairing.Kind.PAIRED, matched.kind());
        assertEquals(matched.ticket(), pairs.session(b, 6).ticket());
        assertEquals(b, matched.peer());
        pairs.clear(a);
        pairs.enqueue(a, 8);
        var searching = pairs.session(a, 8);
        assertEquals(Pairing.Kind.SEARCHING, searching.kind());
        assertEquals(120, searching.seconds(8));
        pairs.enqueue(b, 9);
        assertEquals(b, pairs.match(a, 10, (x, y) -> true));
        assertNotEquals(searching, pairs.session(a, 10));
        assertNotEquals(matched, pairs.session(a, 10));
    }
}
