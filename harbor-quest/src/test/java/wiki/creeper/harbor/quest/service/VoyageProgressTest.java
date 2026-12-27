package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.fishing.api.CatchSource;

class VoyageProgressTest {
    private final UUID player = UUID.randomUUID();
    private final Flags flags = new Flags();
    private final VoyageProgress voyage =
            new VoyageProgress(flags, LoggerFactory.getLogger(getClass()));

    @Test
    void pausedGuideStillCountsOneCatchAndSaleAcrossAReconnect() {
        voyage.guide(player, false);
        voyage.sale(player);
        assertFalse(voyage.sold(player));
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        var reconnect = new VoyageProgress(flags, LoggerFactory.getLogger(getClass()));
        assertTrue(reconnect.caught(player));
        reconnect.sale(player);
        reconnect.sale(player);
        assertTrue(voyage.sold(player));
        assertEquals(Optional.of("off"), flags.playerValue(player, VoyageProgress.MODE));
        assertEquals(3, flags.writes);
    }

    @Test
    void eventsDuringArrivalDelayNeedNoHud() {
        voyage.guide(player, true);
        var guides = new VoyageGuides();
        var pending = guides.start(player, true);
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        assertTrue(pending.waiting);
        voyage.sale(player);
        assertTrue(voyage.sold(player));
        assertFalse(voyage.sold(UUID.randomUUID()));
    }

    @Test
    void unrelatedOrReleasedCatchesAndPreStorySalesDoNotAdvance() {
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        assertEquals(0, flags.writes);
        voyage.guide(player, true);
        voyage.catchFish(player, CatchSource.BOSS, false, () -> true);
        voyage.catchFish(player, CatchSource.TRAP, false, () -> true);
        voyage.catchFish(player, CatchSource.ROD, true, () -> true);
        voyage.catchFish(player, CatchSource.ROD, false, () -> false);
        voyage.sale(player);
        assertFalse(voyage.caught(player));
        assertFalse(voyage.sold(player));
        assertEquals(1, flags.writes);
    }

    @Test
    void quitBeforeSuccessfulReceiptUsesOnlyThatPlayersPendingTrade() {
        voyage.guide(player, true);
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        var receipt = new CompletableFuture<Void>();
        voyage.departing(player, receipt);
        flags.offline = true;
        receipt.complete(null);
        voyage.sale(UUID.randomUUID());
        assertEquals(2, flags.writes);
        voyage.sale(player);
        voyage.sale(player);
        voyage.settled(player, receipt);
        flags.offline = false;
        assertTrue(voyage.sold(player));
        assertEquals(3, flags.writes);
    }

    @Test
    void failedSaleOrUnrelatedTradeNeverCompletesTheTutorial() {
        voyage.guide(player, true);
        voyage.catchFish(player, CatchSource.ROD, false, () -> true);
        var receipt = new CompletableFuture<Void>();
        voyage.departing(player, receipt);
        flags.offline = true;
        receipt.completeExceptionally(new IllegalStateException());
        voyage.settled(player, receipt);
        voyage.sale(player);
        flags.offline = false;
        assertFalse(voyage.sold(player));
        assertTrue(voyage.caught(player));
        assertEquals(2, flags.writes);
    }

    @Test
    void reopeningTheSameGuideDoesNotRewriteItsFlag() {
        voyage.guide(player, true);
        voyage.guide(player, true);
        voyage.guide(player, false);
        voyage.guide(player, false);
        assertEquals(2, flags.writes);
        assertEquals(Optional.of("off"), flags.playerValue(player, VoyageProgress.MODE));
    }

    private static final class Flags implements FlagService {
        final Map<UUID, Map<String, String>> data = new HashMap<>();
        boolean offline;
        int writes;

        @Override
        public boolean hasPlayer(UUID id, String flag) {
            return playerValue(id, flag).isPresent();
        }

        @Override
        public Optional<String> playerValue(UUID id, String flag) {
            return offline
                    ? Optional.empty()
                    : Optional.ofNullable(data.getOrDefault(id, Map.of()).get(flag));
        }

        @Override
        public CompletableFuture<Void> setPlayer(UUID id, Scope scope, String flag, String value) {
            assertEquals(Scope.PERM, scope);
            writes++;
            data.computeIfAbsent(id, k -> new HashMap<>())
                    .put(FlagService.requireName(flag), value);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> unsetPlayer(UUID id, String key) {
            throw new AssertionError();
        }

        @Override
        public boolean hasServer(String key) {
            throw new AssertionError();
        }

        @Override
        public Optional<String> serverValue(String key) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> setServer(String key, String value, boolean seasonal) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetServer(String key) {
            throw new AssertionError();
        }
    }
}
