package wiki.creeper.harbor.world.treasure;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.mail.TradeGuard;

class TreasureJournalTest {
    @Test
    void oneCompletedReceiptCannotReleaseAnotherPendingSettlement() {
        var gate = new TreasureSettlements();
        var id = UUID.randomUUID();
        var a = new CompletableFuture<Void>();
        var b = new CompletableFuture<Void>();
        gate.track(id, a);
        gate.track(id, b);
        assertSame(HandoffBlocker.ALLOW, gate.check(UUID.randomUUID()));
        a.complete(null);
        var delay = assertInstanceOf(HandoffBlocker.Delay.class, gate.check(id));
        assertFalse(delay.until().isDone());
        b.complete(null);
        assertTrue(delay.until().isDone());
        assertSame(HandoffBlocker.ALLOW, gate.check(id));
        gate.track(id, CompletableFuture.failedFuture(new IllegalStateException("rolled back")));
        assertSame(HandoffBlocker.ALLOW, gate.check(id));
    }

    @Test
    void onlyTheFirstCommittedMapCountsEvenWhenTheRecipientHasLeft() {
        var flags = new Flags();
        var id = new UUID(2, 3);
        TreasureJournal.record(flags, id, false, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, true, "floating_barrel", "common").join();
        TreasureJournal.record(flags, id, true, "other", "floating").join();
        assertEquals(0, flags.writes);
        TreasureJournal.record(flags, id, true, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, false, "old_pier_sand", "common").join();
        TreasureJournal.record(flags, id, true, "bay_shoal", "ghost").join();
        assertEquals(1, flags.writes);
    }

    private static List<TreasureJournal.Letter> rewards() {
        return List.of(
                new TreasureJournal.Letter("treasure:test:0", c -> fail("must not reissue")),
                new TreasureJournal.Letter("salvage:test", c -> fail("must not reissue")));
    }

    @Test
    void twoReceiptsReleaseTheRealTradeGuardInOrderAndHoldTheSessionUntilBothFinish() {
        UUID player = UUID.randomUUID();
        AtomicInteger saves = new AtomicInteger();
        var guard = new TradeGuard(u -> saves.incrementAndGet(), u -> false);
        var loot = new CompletableFuture<Boolean>();
        var salvage = new CompletableFuture<Boolean>();
        var work =
                TreasureJournal.deliver(
                        rewards(),
                        ref ->
                                guard.begin(player)
                                        .orElseThrow()
                                        .track(ref.startsWith("treasure:") ? loot : salvage));
        assertTrue(guard.busy(player));
        assertFalse(work.isDone());
        loot.complete(true);
        assertTrue(guard.busy(player));
        assertEquals(1, saves.get());
        assertFalse(work.isDone());
        salvage.complete(true);
        assertTrue(work.join());
        assertFalse(guard.busy(player));
        assertEquals(2, saves.get());
    }

    @Test
    void transferBetweenLettersLeavesTheSecondOneInMail() {
        UUID player = UUID.randomUUID();
        var frozen = new java.util.concurrent.atomic.AtomicBoolean();
        var guard = new TradeGuard(u -> frozen.set(true), u -> frozen.get());
        AtomicInteger delivered = new AtomicInteger();
        var result =
                TreasureJournal.deliver(
                        rewards(),
                        ref -> {
                            var ticket = guard.begin(player);
                            if (ticket.isEmpty()) return CompletableFuture.completedFuture(false);
                            delivered.incrementAndGet();
                            return ticket.orElseThrow()
                                    .track(CompletableFuture.completedFuture(true));
                        });
        assertFalse(result.join());
        assertEquals(1, delivered.get());
    }

    @Test
    void noSpaceDoesNotDiscardTheOtherLetterOrReissueEitherReward() {
        AtomicInteger attempts = new AtomicInteger();
        assertFalse(
                TreasureJournal.deliver(
                                rewards(),
                                ref ->
                                        CompletableFuture.completedFuture(
                                                attempts.incrementAndGet() == 2))
                        .join());
        assertEquals(2, attempts.get());
    }

    @Test
    void aLookupFailureCannotProduceASecondPaymentOrAnotherMailBatch() {
        AtomicInteger attempts = new AtomicInteger();
        var work =
                TreasureJournal.deliver(
                        rewards(),
                        ref -> {
                            attempts.incrementAndGet();
                            return CompletableFuture.failedFuture(new IllegalStateException());
                        });
        assertTrue(work.isCompletedExceptionally());
        assertEquals(1, attempts.get());
    }

    private static final class Flags implements FlagService {
        int writes;

        @Override
        public boolean hasPlayer(UUID player, String flag) {
            assertEquals("journey/dig", flag);
            return writes > 0;
        }

        @Override
        public CompletableFuture<Void> setPlayer(
                UUID player, Scope scope, String flag, String value) {
            assertEquals(Scope.SEASON, scope);
            assertEquals("journey/dig", flag);
            assertEquals("1", value);
            writes++;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public Optional<String> playerValue(UUID player, String flag) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetPlayer(UUID player, String flag) {
            throw new AssertionError();
        }

        @Override
        public boolean hasServer(String flag) {
            throw new AssertionError();
        }

        @Override
        public Optional<String> serverValue(String flag) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> setServer(String flag, String value, boolean seasonal) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetServer(String flag) {
            throw new AssertionError();
        }
    }
}
