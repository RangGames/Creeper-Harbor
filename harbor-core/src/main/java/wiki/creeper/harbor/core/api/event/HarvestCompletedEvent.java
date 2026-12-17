package wiki.creeper.harbor.core.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** One successful gathering action, regardless of bonus loot. */
public final class HarvestCompletedEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public HarvestCompletedEvent(Player player) {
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
