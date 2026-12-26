package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class DungeonSettlementTest {
    private final ArrayDeque<Runnable> timers = new ArrayDeque<>();
    private final List<Long> delays = new ArrayList<>();
    private final CompletableFuture<Void> publication = new CompletableFuture<>();
    private final CompletableFuture<Void> refund = new CompletableFuture<>();
    private int attempts;
    private int refunds;
    private int published;

    private void schedule(long delay, Runnable retry) {
        delays.add(delay);
        timers.addLast(retry);
    }

    private CompletableFuture<Void> settle(int failures) {
        return new DungeonSettlement(
                        () ->
                                ++attempts <= failures
                                        ? CompletableFuture.failedFuture(
                                                new IllegalStateException("database"))
                                        : CompletableFuture.completedFuture(true),
                        () -> {
                            published++;
                            return publication;
                        },
                        error -> {
                            refunds++;
                            return refund;
                        },
                        this::schedule,
                        Runnable::run)
                .start();
    }

    @Test
    void sessionStaysHeldAcrossBothRetriesAndCachePublication() {
        var hold = settle(2);
        assertFalse(hold.isDone());
        timers.removeFirst().run();
        assertFalse(hold.isDone());
        timers.removeFirst().run();
        assertFalse(hold.isDone());
        assertEquals(1, published);
        assertEquals(List.of(20L, 40L), delays);
        publication.complete(null);
        assertTrue(hold.isDone());
        assertFalse(hold.isCompletedExceptionally());
        assertEquals(3, attempts);
        assertEquals(0, refunds);
    }

    @Test
    void finalFailureKeepsTheSessionUntilTheRefundIsKnown() {
        var hold = settle(3);
        timers.removeFirst().run();
        timers.removeFirst().run();
        assertFalse(hold.isDone());
        assertEquals(3, attempts);
        assertEquals(0, published);
        assertEquals(1, refunds);
        refund.complete(null);
        assertTrue(hold.isDone());
        assertTrue(timers.isEmpty());
    }

    @Test
    void failureAfterCommitNeverReplaysOrRefundsTheTransaction() {
        var hold = settle(0);
        publication.completeExceptionally(new IllegalStateException("notification"));
        assertTrue(hold.isCompletedExceptionally());
        assertTrue(timers.isEmpty());
        assertEquals(1, attempts);
        assertEquals(0, refunds);
    }

    @Test
    void rejectedDuplicateHasNoSideEffects() {
        var hold =
                new DungeonSettlement(
                                () -> CompletableFuture.completedFuture(false),
                                () -> fail("duplicate notification"),
                                error -> fail("duplicate refund"),
                                this::schedule,
                                Runnable::run)
                        .start();
        assertTrue(hold.isDone());
        assertFalse(hold.isCompletedExceptionally());
        assertTrue(timers.isEmpty());
    }
}
