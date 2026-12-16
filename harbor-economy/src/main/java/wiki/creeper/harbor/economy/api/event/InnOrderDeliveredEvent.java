package wiki.creeper.harbor.economy.api.event;

import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import wiki.creeper.harbor.common.id.ItemId;

/** One accepted dish, fired on the main thread only after the daily ledger entry commits. */
public final class InnOrderDeliveredEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID player;
    private final ItemId dish;

    public InnOrderDeliveredEvent(UUID player, ItemId dish) {
        this.player = player;
        this.dish = dish;
    }

    public UUID player() {
        return player;
    }

    public ItemId dish() {
        return dish;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
