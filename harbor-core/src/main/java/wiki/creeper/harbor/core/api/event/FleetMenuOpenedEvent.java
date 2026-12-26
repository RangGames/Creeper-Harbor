package wiki.creeper.harbor.core.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A crew member opened their fleet menu. Guest views and live menu refreshes do not count. */
public final class FleetMenuOpenedEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public FleetMenuOpenedEvent(Player player) {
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
