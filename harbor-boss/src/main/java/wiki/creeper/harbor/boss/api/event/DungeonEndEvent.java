package wiki.creeper.harbor.boss.api.event;

import java.util.List;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * Undersea ruins dungeon run end (proposed). Fired on the main thread before rewards are granted.
 * Quest or Collection can subscribe to it (dungeon clear objectives); the clear is also recorded as
 * the permanent player flag {@code dungeon_clear/<name>}.
 *
 * @see Result
 */
public final class DungeonEndEvent extends Event {

    /** How the run ended. */
    public enum Result {
        CLEARED,
        FAILED,
        ABORTED
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID run;
    private final HarborId dungeon;
    private final Result result;
    private final List<UUID> members;
    private final long durationMs;
    private final int roomsCleared;

    public DungeonEndEvent(
            UUID run,
            HarborId dungeon,
            Result result,
            List<UUID> members,
            long durationMs,
            int roomsCleared) {
        this.run = run;
        this.dungeon = dungeon;
        this.result = result;
        this.members = List.copyOf(members);
        this.durationMs = durationMs;
        this.roomsCleared = roomsCleared;
    }

    public UUID run() {
        return run;
    }

    /** Dungeon ID (harbor:dungeon/&lt;name&gt;). */
    public HarborId dungeon() {
        return dungeon;
    }

    public Result result() {
        return result;
    }

    /** Members still in the run at the end. */
    public List<UUID> members() {
        return members;
    }

    public long durationMs() {
        return durationMs;
    }

    public int roomsCleared() {
        return roomsCleared;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
