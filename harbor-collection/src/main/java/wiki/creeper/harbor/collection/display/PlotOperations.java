package wiki.creeper.harbor.collection.display;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Main-thread queue. Unrelated plots can still load or save concurrently. */
final class PlotOperations {
    private final Map<Long, CompletableFuture<Void>> tails = new HashMap<>();
    private final Executor main;

    PlotOperations(Executor main) {
        this.main = main;
    }

    <T> CompletableFuture<T> submit(long plot, Supplier<CompletableFuture<T>> work) {
        var gate = new CompletableFuture<Void>();
        var previous = tails.put(plot, gate);
        var ready = previous == null ? CompletableFuture.<Void>completedFuture(null) : previous;
        var result = ready.thenComposeAsync(ignored -> work.get(), main);
        // Cleanup must still run if an API caller cancels the returned future.
        var finished =
                result.whenCompleteAsync(
                        (v, err) -> {
                            tails.remove(plot, gate);
                            gate.complete(null);
                        },
                        main);
        return finished.copy();
    }
}
