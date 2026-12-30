package wiki.creeper.harbor.core.api;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;

/** Main-thread hook for successful player actions outside normal menus. Passive chat only. */
@FunctionalInterface
public interface ContentGuides {
    void used(Player player, GuideTopic topic);
}
