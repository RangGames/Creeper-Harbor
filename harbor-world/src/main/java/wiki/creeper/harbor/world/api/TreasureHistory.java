package wiki.creeper.harbor.world.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Read-only recovery from committed treasure claims. No reward is replayed. */
public interface TreasureHistory {
    /** Committed claims at login, excluding any live events already handled this session. */
    record Totals(int digs, int barrels) {
        public static final Totals EMPTY = new Totals(0, 0);
    }

    /** Use as a lower bound only. Claim journals are archived between seasons. */
    default Totals atLogin(UUID player) {
        return Totals.EMPTY;
    }

    /** Latest non-barrel dig this season, as epoch milliseconds, or zero. Completes off-thread. */
    CompletableFuture<Long> latestDig(UUID player);
}
