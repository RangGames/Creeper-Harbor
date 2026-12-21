package wiki.creeper.harbor.social.hud;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.world.api.RegionService;

/** Loaded only on backends with the optional World module. */
final class WorldLocation {
    private WorldLocation() {}

    static Component resolve(HarborApi api, Player player) {
        var msg = api.messages();
        var world = player.getWorld().getName();
        var service = api.service(RegionService.class).orElse(null);
        if (service == null || api.infra().serverId().equals("island"))
            return WorldStatus.fallback(msg, world);
        var pos = Objects.requireNonNull(player.getLocation());
        var region = service.regionAt(pos).orElse(null);
        if (region == null) return WorldStatus.fallback(msg, world);
        for (String area : service.areasAt(pos)) {
            String key = WorldStatus.PLACES + area;
            if (msg.has(key)) return msg.get(key);
        }
        String key = WorldStatus.PLACES + region.id().id().path().substring("region/".length());
        return msg.has(key) ? msg.get(key) : Component.text(region.name());
    }
}
