package wiki.creeper.harbor.social.profile;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.world.api.RegionInfo;
import wiki.creeper.harbor.world.api.RegionService;

/** Bridge (loaded only when Harbor-World is enabled): the name of the region a player is in. */
public final class RegionNames {

    private RegionNames() {}

    public static String of(HarborApi api, Player player) {
        return api.service(RegionService.class)
                .flatMap(r -> r.current(player.getUniqueId()).flatMap(r::region))
                .map(RegionInfo::name)
                .orElse("");
    }
}
