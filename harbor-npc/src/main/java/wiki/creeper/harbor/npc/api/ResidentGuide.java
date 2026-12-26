package wiki.creeper.harbor.npc.api;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.NpcId;

/** A temporary walking route to a resident. The player's tracked quest is left intact. */
public interface ResidentGuide {
    boolean following(Player player, NpcId npc);

    void toggle(Player player, NpcId npc);
}
