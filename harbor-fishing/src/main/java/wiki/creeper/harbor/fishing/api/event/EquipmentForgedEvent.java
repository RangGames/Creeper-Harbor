package wiki.creeper.harbor.fishing.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** The player's hand has been replaced with the upgraded tool. Socket changes do not fire this. */
public final class EquipmentForgedEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final boolean net;
    private final int level;

    public EquipmentForgedEvent(Player player, boolean net, int level) {
        super(player);
        this.net = net;
        this.level = level;
    }

    public boolean net() {
        return net;
    }

    public int level() {
        return level;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
