package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.boss.encounter.RewardBatch.Result;

class RewardBatchTest {
    private final UUID player = UUID.randomUUID();
    private final UUID encounter = UUID.randomUUID();

    private PendingReward row(String kind) {
        return new PendingReward(
                PendingReward.idFor(encounter, player, kind),
                encounter,
                player,
                kind,
                List.of(new PendingReward.Entry("item", "item/loot", 1, null)));
    }

    @Test
    void retriesOnlyRowsThatCouldNotBeGranted() {
        var ready = row("loot");
        var full = row("dungeon");
        var missing = row("refund");
        var rows = List.of(ready, full, missing);
        var markers = new HashSet<String>();
        var first =
                RewardBatch.claim(
                        rows,
                        markers,
                        reward ->
                                switch (reward.kind()) {
                                    case "dungeon" -> Result.FULL;
                                    case "refund" -> Result.UNAVAILABLE;
                                    default -> Result.GRANTED;
                                });
        assertEquals(List.of(ready.id()), first.close());
        assertTrue(first.full());
        assertTrue(first.unavailable());

        var retry = new ArrayList<UUID>();
        var second =
                RewardBatch.claim(
                        rows,
                        markers,
                        reward -> {
                            retry.add(reward.id());
                            return Result.GRANTED;
                        });
        assertEquals(List.of(full.id(), missing.id()), retry);
        assertEquals(List.of(ready.id(), full.id(), missing.id()), second.close());
        assertFalse(second.full());
        assertFalse(second.unavailable());
    }

    @Test
    void emptyPayloadCannotBeAcknowledgedAsDelivered() {
        var row = PendingReward.fromJson(UUID.randomUUID(), encounter, player, "{}");
        var batch = RewardBatch.claim(List.of(row), new HashSet<>(), reward -> fail());
        assertTrue(batch.unavailable());
        assertTrue(batch.close().isEmpty());
    }

    @Test
    void failedSaveNeverClosesRowsAndRetryDoesNotGrantTwice() {
        var pending = row("loot");
        var rows = List.of(pending);
        var markers = new HashSet<String>();
        var batch = RewardBatch.claim(rows, markers, reward -> Result.GRANTED);
        var save = new CompletableFuture<Void>();
        var closed = new ArrayList<UUID>();
        var result =
                batch.afterSave(
                        save,
                        ids -> {
                            closed.addAll(ids);
                            return CompletableFuture.completedFuture(null);
                        });
        assertFalse(result.isDone());
        assertTrue(closed.isEmpty());
        save.completeExceptionally(new IllegalStateException("save failed"));
        assertTrue(result.isCompletedExceptionally());
        assertTrue(closed.isEmpty());

        // An inventory saved on quit contains the marker even if the initial flush failed.
        var rejoin = RewardBatch.claim(rows, new HashSet<>(markers), reward -> fail());
        rejoin.afterSave(
                        CompletableFuture.completedFuture(null),
                        ids -> {
                            closed.addAll(ids);
                            return CompletableFuture.completedFuture(null);
                        })
                .join();
        assertEquals(List.of(pending.id()), closed);

        // A crash before the inventory save instead loses both marker and item.
        var recovery = RewardBatch.claim(rows, new HashSet<>(), reward -> Result.GRANTED);
        assertEquals(List.of(pending.id()), recovery.close());
    }
}
