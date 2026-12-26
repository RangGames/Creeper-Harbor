package wiki.creeper.harbor.world.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Read-only recovery from committed treasure claims. No reward is replayed. */
public interface TreasureHistory {
    /** Latest non-barrel dig this season, as epoch milliseconds, or zero. Completes off-thread. */
    CompletableFuture<Long> latestDig(UUID player);
}
