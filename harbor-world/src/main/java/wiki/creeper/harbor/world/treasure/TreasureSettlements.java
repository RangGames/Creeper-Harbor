package wiki.creeper.harbor.world.treasure;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import wiki.creeper.harbor.core.api.HandoffBlocker;

/** Keep the source bag writable until all journal callbacks and receipts finish. */
final class TreasureSettlements {
    private final ConcurrentHashMap<UUID, CompletableFuture<?>> pending = new ConcurrentHashMap<>();

    void track(UUID player, CompletableFuture<?> work) {
        var group = pending.merge(player, work, (a, b) -> CompletableFuture.allOf(a, b));
        var _ = group.whenComplete((result, failure) -> pending.remove(player, group));
    }

    HandoffBlocker.Verdict check(UUID player) {
        var group = pending.get(player);
        return group == null || group.isDone()
                ? HandoffBlocker.ALLOW
                : new HandoffBlocker.Delay(group);
    }
}
