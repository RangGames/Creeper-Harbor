package wiki.creeper.harbor.boss.dungeon;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/**
 * A cheap preflight avoids building rooms for exhausted parties. The final transaction still checks
 * everyone.
 */
final class DungeonLimits {
    private DungeonLimits() {}

    static CompletableFuture<List<UUID>> exhausted(
            WeeklyLimitService limits, List<UUID> party, String key, int daily) {
        if (key.isEmpty()) return CompletableFuture.completedFuture(List.of());
        var counts =
                party.stream()
                        .map(
                                id ->
                                        limits.remaining(id, key, daily)
                                                .thenApply(
                                                        count ->
                                                                count.exhausted()
                                                                        ? List.of(id)
                                                                        : List.<UUID>of()))
                        .toList();
        return CompletableFuture.allOf(counts.toArray(CompletableFuture<?>[]::new))
                .thenApply(_ -> counts.stream().flatMap(done -> done.join().stream()).toList());
    }
}
