package wiki.creeper.harbor.fishing.food;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Order immediate food replacements and removals for each player, without blocking a server tick.
 */
final class FoodWrites {
    private final ConcurrentHashMap<UUID, CompletableFuture<Void>> pending =
            new ConcurrentHashMap<>();

    CompletableFuture<Void> append(UUID player, Supplier<CompletableFuture<Void>> write) {
        var next =
                pending.compute(
                        player,
                        (key, previous) ->
                                (previous == null
                                                ? CompletableFuture.<Void>completedFuture(null)
                                                : previous.exceptionally(failure -> null))
                                        .thenCompose(ignored -> write.get()));
        return next.whenComplete((ignored, failure) -> pending.remove(player, next));
    }
}
