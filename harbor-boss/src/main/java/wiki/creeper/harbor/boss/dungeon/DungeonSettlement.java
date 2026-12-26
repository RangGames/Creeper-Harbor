package wiki.creeper.harbor.boss.dungeon;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** One session hold spans all payout attempts, backoff and the final cache update or refund. */
record DungeonSettlement(
        Supplier<CompletableFuture<Boolean>> commit,
        Supplier<CompletableFuture<Void>> publish,
        Function<Throwable, CompletableFuture<Void>> refund,
        BiConsumer<Long, Runnable> later,
        Executor main) {

    CompletableFuture<Void> start() {
        // Only the database operation may be retried. A failed notification must never turn
        // an already-committed payout into another grant or a refund.
        return attempt(0)
                .exceptionallyComposeAsync(error -> refund.apply(error).thenApply(_ -> false), main)
                .thenComposeAsync(
                        paid ->
                                Boolean.TRUE.equals(paid)
                                        ? publish.get()
                                        : CompletableFuture.completedFuture(null),
                        main);
    }

    private CompletableFuture<Boolean> attempt(int failures) {
        CompletableFuture<Boolean> work;
        try {
            work = commit.get();
        } catch (RuntimeException error) {
            work = CompletableFuture.failedFuture(error);
        }
        if (failures >= 2) return work;
        return work.exceptionallyComposeAsync(
                error -> {
                    var resume = new CompletableFuture<Void>();
                    later.accept(20L * (failures + 1), () -> resume.complete(null));
                    return resume.thenCompose(_ -> attempt(failures + 1));
                },
                main);
    }
}
