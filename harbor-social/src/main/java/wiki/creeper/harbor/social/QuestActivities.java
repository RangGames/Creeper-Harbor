package wiki.creeper.harbor.social;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.api.ObjectiveSignal;

/** Optional Quest bridge. Other social features still work without the Quest plugin. */
public final class QuestActivities {
    private QuestActivities() {}

    public static void signal(HarborApi api, Player player, String target) {
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Quest")) {
            api.service(ObjectiveSignal.class)
                    .ifPresent(s -> s.signal(player, "activity", target, 1));
        }
    }
}
