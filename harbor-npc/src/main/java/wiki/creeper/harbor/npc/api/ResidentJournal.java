package wiki.creeper.harbor.npc.api;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.HarborId;

/** A player's discoveries. Other menus should never infer tastes from an NPC's content table. */
public interface ResidentJournal {
    List<Component> reactions(Player player, HarborId item);
}
