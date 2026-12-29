package wiki.creeper.harbor.economy.api.event;

import java.util.List;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.Quality;

/** After an NPC sale is committed (Quest deliver objectives, etc.). */
public final class FishSoldEvent extends Event {

    /** One sale line. */
    public record Line(FishId fish, Quality quality, double sizeCm, long price, int cents) {
        public Line(FishId fish, Quality quality, double sizeCm, long price) {
            this(fish, quality, sizeCm, price, 0);
        }
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final List<Line> lines;
    private final long total;

    private final int cents;

    public int cents() {
        return cents;
    }

    public FishSoldEvent(UUID player, List<Line> lines, long total) {
        this(player, lines, total, 0);
    }

    public FishSoldEvent(UUID player, List<Line> lines, long total, int cents) {
        this.cents = cents;
        this.player = player;
        this.lines = List.copyOf(lines);
        this.total = total;
    }

    public UUID player() {
        return player;
    }

    public List<Line> lines() {
        return lines;
    }

    public long total() {
        return total;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
