package wiki.creeper.harbor.quest.api;

import java.util.List;
import org.bukkit.entity.Player;

/** Main-thread display projection. Counts include live inventory and gauge objectives. */
public interface QuestHudService {
    record Goal(String text, int value, int total) {}

    record Card(String name, boolean main, List<Goal> goals) {}

    List<Card> cards(Player player);
}
