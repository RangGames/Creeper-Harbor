package wiki.creeper.harbor.social.fortune;

import java.util.Optional;
import java.util.UUID;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.world.api.RegionService;

/** Bridge (used only when Harbor-World is enabled): the region a player is in. */
final class WorldRegion {

    private WorldRegion() {}

    static Optional<String> current(HarborApi api, UUID player) {
        return api.service(RegionService.class)
                .flatMap(r -> r.current(player))
                .map(id -> id.id().toString());
    }
}
