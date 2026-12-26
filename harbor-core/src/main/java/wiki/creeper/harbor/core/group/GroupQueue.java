package wiki.creeper.harbor.core.group;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/** Sequence one player's requests without serializing other players or waiting on a tick thread. */
public final class GroupQueue {
    // Bound one player to eight pending requests (proposed value).
    private final Map<UUID, CompletableFuture<Void>> tails = new HashMap<>();
    private final Map<UUID, Integer> pending = new HashMap<>();
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;

    public GroupQueue(HarborApi api, Tasks tasks, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
    }

    public void run(Player p, Supplier<CompletableFuture<?>> action) {
        UUID id = p.getUniqueId();
        if (api.players().frozen(id)) {
            api.messages().send(p, "group.moving");
            return;
        }
        if (pending.getOrDefault(id, 0) >= 8) {
            api.messages().send(p, "group.limit");
            return;
        }
        pending.merge(id, 1, Integer::sum);
        var next = new CompletableFuture<Void>();
        var prev = tails.put(id, next);
        api.players().holdSession(id, next);
        Runnable start =
                () -> {
                    if (!p.isOnline() || api.players().frozen(id)) {
                        if (p.isOnline()) api.messages().send(p, "group.moving");
                        next.complete(null);
                        return;
                    }
                    try {
                        var _ =
                                action.get()
                                        .whenCompleteAsync(
                                                (v, error) -> {
                                                    if (error == null) next.complete(null);
                                                    else next.completeExceptionally(error);
                                                },
                                                tasks.main());
                    } catch (RuntimeException ex) {
                        next.completeExceptionally(ex);
                    }
                };
        var _ =
                next.handle(
                        (v, error) -> {
                            pending.computeIfPresent(id, (u, n) -> n == 1 ? null : n - 1);
                            tails.remove(id, next);
                            if (error != null) {
                                log.warn("Group command failed", error);
                                if (p.isOnline()) api.messages().send(p, "group.failed");
                            }
                            return null;
                        });
        if (prev == null) start.run();
        else {
            var _ =
                    prev.handle(
                            (v, error) -> {
                                start.run();
                                return null;
                            });
        }
    }
}
