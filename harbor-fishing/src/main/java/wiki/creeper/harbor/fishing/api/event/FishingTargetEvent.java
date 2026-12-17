package wiki.creeper.harbor.fishing.api.event;

import java.util.List;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;

/** Fresh natural rolls only. The eligibility check uses the bobber's original roll context. */
public final class FishingTargetEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Predicate<FishDef> eligible;
    private final List<String> areas;
    private final String time;
    private FishDef fish;
    private Runnable bite = () -> {};

    public FishingTargetEvent(
            Player player,
            FishDef fish,
            List<String> areas,
            String time,
            Predicate<FishDef> eligible) {
        super(player);
        this.fish = fish;
        this.areas = List.copyOf(areas);
        this.time = time;
        this.eligible = eligible;
    }

    public RegionId region() {
        return fish.region();
    }

    public List<String> areas() {
        return areas;
    }

    public String time() {
        return time;
    }

    public FishDef fish() {
        return fish;
    }

    public boolean accepts(FishDef target) {
        return region().equals(target.region())
                && !target.grade().isAtLeast(Grade.LEGENDARY)
                && eligible.test(target);
    }

    public void assist(FishDef target, boolean select, Runnable onBite) {
        if (!accepts(target) || fish.grade().isAtLeast(Grade.LEGENDARY)) return;
        bite = onBite;
        if (select) fish = target;
    }

    public Runnable onBite() {
        return bite;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
