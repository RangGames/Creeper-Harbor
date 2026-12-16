package wiki.creeper.harbor.social.gather;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.api.ObjectiveSignal;

/** Isolate the optional Quest API from the gathering listener. */
final class GatherSignals {
    private GatherSignals() {}

    static void picked(HarborApi api, Player player, String reward) {
        api.service(ObjectiveSignal.class)
                .ifPresent(s -> s.signal(player, "gather", GatherRules.target(reward), 1));
    }

    static void pair(HarborApi api, Player first, Player second) {
        api.service(ObjectiveSignal.class)
                .ifPresent(
                        s -> {
                            s.signal(first, "gather_pair", "any", 1);
                            s.signal(second, "gather_pair", "any", 1);
                        });
    }
}
