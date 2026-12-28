package wiki.creeper.harbor.npc.api;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Location;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborApi;

/** Limits journal disclosures only. Quest objectives keep their own targeting rules. */
@FunctionalInterface
public interface ResidentVisibility {
    boolean visible(UUID player, Location destination);

    static boolean allowed(HarborApi api, UUID player, Location destination) {
        return api.service(ResidentVisibility.class)
                .map(policy -> policy.visible(player, destination))
                .orElse(api.infra().role() != ServerRole.MAIN);
    }

    /** Non-regional destinations (such as the lobby) have no visit requirement. */
    static boolean discovered(Optional<RegionId> region, Predicate<RegionId> visited) {
        return region.isEmpty() || visited.test(region.get());
    }
}
