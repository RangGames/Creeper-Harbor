package wiki.creeper.harbor.quest.bridge;

import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import wiki.creeper.harbor.npc.api.ResidentVisibility;
import wiki.creeper.harbor.quest.api.RegionProgressProvider;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.world.api.QuestTitleProvider;
import wiki.creeper.harbor.world.api.RegionService;

/**
 * World link (optional). Registers World's "highest unlocked region" (full entry requirements) with
 * a higher priority than Quest's default implementation (level + unlock quest). This class is
 * loaded only when Harbor-World is enabled.
 */
public final class WorldRegionProgress {

    private WorldRegionProgress() {}

    public static Optional<Boolean> ownsShip(java.util.UUID owner, String path) {
        var service =
                Bukkit.getServicesManager().load(wiki.creeper.harbor.world.api.ShipService.class);
        if (service == null) return Optional.empty();
        return Optional.of(
                service.ships(owner).stream().anyMatch(ship -> ship.type().path().equals(path)));
    }

    public static boolean register(Plugin plugin, QuestEngine engine) {
        RegionService regions = Bukkit.getServicesManager().load(RegionService.class);
        if (regions == null) {
            return false;
        }
        Bukkit.getServicesManager()
                .register(
                        QuestTitleProvider.class,
                        id -> engine.def(id).map(QuestDef::name),
                        plugin,
                        ServicePriority.Normal);
        ResidentVisibility visibility =
                (player, destination) ->
                        ResidentVisibility.discovered(
                                regions.regionAt(destination).map(info -> info.id()),
                                region -> regions.hasVisited(player, region));
        Bukkit.getServicesManager()
                .register(ResidentVisibility.class, visibility, plugin, ServicePriority.Normal);
        RegionProgressProvider provider =
                uuid -> {
                    Player player = Bukkit.getPlayer(uuid);
                    return player == null
                            ? Optional.empty()
                            : Optional.of(regions.highestUnlocked(player).id());
                };
        Bukkit.getServicesManager()
                .register(RegionProgressProvider.class, provider, plugin, ServicePriority.High);
        return true;
    }
}
