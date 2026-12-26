package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.season.api.LimitResult;

class RewardQuotaTest {
    @Test
    void transientFailureRetriesTheReadAndKeepsSevenMisses() {
        var delayed = new ArrayDeque<Runnable>();
        var attempts = new AtomicInteger();
        var stored = Map.of("harbor:item/line/lord_scale", 7);
        var read =
                RewardQuota.readPity(
                        () ->
                                attempts.incrementAndGet() == 1
                                        ? CompletableFuture.failedFuture(
                                                new SQLException("unavailable"))
                                        : CompletableFuture.completedFuture(stored),
                        delayed::addLast);
        assertFalse(read.isDone());
        assertEquals(1, delayed.size());
        delayed.removeFirst().run();
        assertEquals(stored, read.join());
        assertEquals(2, attempts.get());
        assertTrue(delayed.isEmpty());
    }

    @Test
    void repeatedReadFailuresCannotRollOrOverwritePity() {
        var attempts = new AtomicInteger();
        var rolls = new ArrayList<Map<String, Integer>>();
        var outcome =
                RewardQuota.readPity(
                                () -> {
                                    attempts.incrementAndGet();
                                    return CompletableFuture.failedFuture(
                                            new SQLException("offline"));
                                },
                                Runnable::run)
                        .thenAccept(rolls::add);
        assertTrue(outcome.isCompletedExceptionally());
        assertEquals(3, attempts.get());
        assertTrue(rolls.isEmpty());
    }

    @Test
    void firstClearWithNoRowsRollsNormally() {
        var read =
                RewardQuota.readPity(
                        () -> CompletableFuture.completedFuture(Map.of()), task -> fail());
        assertEquals(Map.of(), read.join());
    }

    @Test
    void restoresOnlyTheOriginalWeekAndOnlyWhenConsumed() {
        var refunded = new ArrayList<Integer>();
        var consumed = new LimitResult(true, 1, 3, 4);
        assertTrue(
                RewardQuota.refund(
                                consumed,
                                week -> {
                                    refunded.add(week);
                                    return CompletableFuture.completedFuture(true);
                                })
                        .join());
        assertEquals(List.of(4), refunded);
        var capped = new LimitResult(false, 3, 3, 5);
        assertFalse(RewardQuota.refund(capped, week -> fail()).join());
    }
}
