package wiki.creeper.harbor.social.profile;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.CollectionService;
import wiki.creeper.harbor.core.api.HarborApi;

/** Bridge (loaded only when Harbor-Collection is enabled): cumulative collection percent. */
final class CollectionFacts {

    private CollectionFacts() {}

    static void put(HarborApi api, UUID player, Map<String, String> out) {
        api.service(CollectionService.class)
                .ifPresent(
                        c ->
                                out.put(
                                        "codex",
                                        String.format(
                                                Locale.ROOT,
                                                "%.1f",
                                                c.percent(player, CollectionScope.TOTAL, null))));
    }
}
