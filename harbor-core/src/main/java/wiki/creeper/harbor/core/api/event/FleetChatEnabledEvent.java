package wiki.creeper.harbor.core.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** The channel switch has committed. Other chat input modes can now yield to fleet chat. */
public final class FleetChatEnabledEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public FleetChatEnabledEvent(Player player) {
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
