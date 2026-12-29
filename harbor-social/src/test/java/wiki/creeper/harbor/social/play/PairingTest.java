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
}
