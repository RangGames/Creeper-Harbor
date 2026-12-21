package wiki.creeper.harbor.jobs.api.event;

import java.util.UUID;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;

/** Final synchronous check after the player confirms, before any gold is charged. */
public final class JobAdvanceCheckEvent extends Event implements Cancellable {
    private boolean cancelled;

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean value) {
        cancelled = value;
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final JobTier tier;
    private final JobLine line;

    public JobAdvanceCheckEvent(UUID player, JobTier tier, JobLine line) {
        this.player = player;
        this.tier = tier;
        this.line = line;
    }

    public UUID player() {
        return player;
    }

    public JobTier tier() {
        return tier;
    }

    public JobLine line() {
        return line;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
