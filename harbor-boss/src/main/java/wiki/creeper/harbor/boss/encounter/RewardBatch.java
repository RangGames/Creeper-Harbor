package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import wiki.creeper.harbor.boss.data.PendingReward;

/** Inventory markers and SQL rows may briefly disagree after a failed save or a restart. */
record RewardBatch(List<UUID> close, boolean full, boolean unavailable) {
    enum Result {
        GRANTED,
        FULL,
        UNAVAILABLE
    }

    static RewardBatch claim(
            List<PendingReward> rows,
            Set<String> delivered,
            Function<PendingReward, Result> grant) {
        List<UUID> close = new ArrayList<>();
        boolean full = false;
        boolean unavailable = false;
        for (PendingReward row : rows) {
            String key = row.id().toString();
            if (delivered.contains(key)) {
                close.add(row.id());
                continue;
            }
            Result result = row.entries().isEmpty() ? Result.UNAVAILABLE : grant.apply(row);
            switch (result) {
                case GRANTED -> {
                    delivered.add(key);
                    close.add(row.id());
                }
                case FULL -> full = true;
                case UNAVAILABLE -> unavailable = true;
            }
        }
        return new RewardBatch(List.copyOf(close), full, unavailable);
    }

    CompletableFuture<Void> afterSave(
            CompletableFuture<Void> save,
            Function<List<UUID>, CompletableFuture<Void>> acknowledge) {
        return save.thenCompose(ignored -> acknowledge.apply(close));
    }
}
