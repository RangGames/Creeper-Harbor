package wiki.creeper.harbor.core.api;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** Network party operations that must be confirmed before the caller continues. Main thread. */
public interface PartyNetwork extends PartyService {
    Optional<Role> combatRole(UUID player);

    String name(UUID id);

    boolean busy(UUID id);

    void combatGuard(Predicate<UUID> locked);

    CompletableFuture<Result> inviteAsync(UUID leader, UUID target);

    CompletableFuture<Result> joinExpedition(UUID guest, UUID leader);
}
