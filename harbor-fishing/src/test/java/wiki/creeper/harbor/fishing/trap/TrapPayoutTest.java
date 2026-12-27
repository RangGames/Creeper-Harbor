package wiki.creeper.harbor.fishing.trap;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class TrapPayoutTest {
    private static final TrapCatch A = new TrapCatch("a", "fish/one", 15, 1, 1);
    private static final TrapCatch B = new TrapCatch("b", "fish/one", 15, 1, 1);
    private static final TrapCatch C = new TrapCatch("c", "fish/other", 12, 2, 1);

    @Test
    void zeroOrOneSlotAndDuplicateClicksOnlySelectAvailableUniqueEntries() {
        var entries = List.of(C, A, A, B);
        assertTrue(TrapPayout.select(entries, 0, _ -> true).isEmpty());
        assertEquals(List.of(A), TrapPayout.select(entries, 1, entry -> !entry.equals(C)));
        assertEquals(List.of(A, B), TrapPayout.select(entries, 8, entry -> !entry.equals(C)));
    }

    @Test
    void sameSpeciesCatchesAndReturnedBaitHaveSeparateStableKeys() {
        assertEquals("trap:42:a", TrapPayout.fishRef(42, A));
        assertEquals("trap:42:b", TrapPayout.fishRef(42, B));
        assertEquals("trapbox:42:0", TrapPayout.boxRef(42, 0));
        assertEquals("trapbox:42:1", TrapPayout.boxRef(42, 1));
    }

    @Test
    void secondClaimWaitsForTheFirstAndAnOfflineRecipientKeepsTheMail() {
        var first = new CompletableFuture<Boolean>();
        var calls = new ArrayList<String>();
        var letters =
                List.of(
                        new TrapPayout.Letter("a", _ -> fail()),
                        new TrapPayout.Letter("b", _ -> fail()));
        var done =
                TrapPayout.deliver(
                        letters,
                        key -> {
                            calls.add(key);
                            return calls.size() == 1
                                    ? first
                                    : CompletableFuture.completedFuture(false);
                        },
                        Runnable::run);
        assertEquals(List.of("a"), calls);
        assertFalse(done.isDone());
        first.complete(true);
        assertFalse(done.join());
        assertEquals(List.of("a", "b"), calls);
    }

    @Test
    void anAmbiguousClaimDoesNotTriggerADirectSecondGrant() {
        var calls = new ArrayList<String>();
        var letters =
                List.of(
                        new TrapPayout.Letter("a", _ -> fail()),
                        new TrapPayout.Letter("b", _ -> fail()));
        var done =
                TrapPayout.deliver(
                        letters,
                        key -> {
                            calls.add(key);
                            return CompletableFuture.failedFuture(
                                    new IllegalStateException("interrupted"));
                        },
                        Runnable::run);
        assertTrue(done.isCompletedExceptionally());
        assertEquals(List.of("a"), calls);
    }
}
