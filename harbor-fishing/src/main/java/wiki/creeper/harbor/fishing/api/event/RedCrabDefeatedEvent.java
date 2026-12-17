package wiki.creeper.harbor.fishing.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Once per eligible contributor on defeat, independent of loot rolls and XP rounding. */
public final class RedCrabDefeatedEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public RedCrabDefeatedEvent(Player player) {
        super(player);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
