package wiki.creeper.harbor.social.fortune;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import wiki.creeper.harbor.collection.api.CollectionCell;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.CollectionService;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * Bridge (loaded only when Harbor-Collection is enabled): the species a player has ever caught,
 * which tell the regions they can reach.
 */
final class CollectionPool {

    private CollectionPool() {}

    static CompletableFuture<Set<String>> caught(HarborApi api, UUID player) {
        return api.service(CollectionService.class)
                .map(
                        c ->
                                c.storedEntries(player, CollectionScope.TOTAL)
                                        .thenApply(CollectionPool::ids))
                .orElse(CompletableFuture.completedFuture(Set.of()));
    }

    private static Set<String> ids(List<CollectionCell> cells) {
        return cells.stream().map(c -> c.fish().id().toString()).collect(Collectors.toSet());
    }
}
