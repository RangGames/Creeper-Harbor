package wiki.creeper.harbor.npc.api.event;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * A cutscene reached one of its {@code fx:} cues that Npc does not draw itself (e.g. {@code
 * lighthouse_ignite}, which Harbor-Quest turns into the lighthouse ignition). Fired on the main
 * thread for each viewer, also for viewers with shader effects off.
 */
public final class CutsceneCueEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final HarborId cutscene;
    private final String cue;
    private final Location camera;

    public CutsceneCueEvent(Player player, HarborId cutscene, String cue, Location camera) {
        this.player = player;
        this.cutscene = cutscene;
        this.cue = cue;
        this.camera = camera;
    }

    public Player player() {
        return player;
    }

    public HarborId cutscene() {
        return cutscene;
    }

    public String cue() {
        return cue;
    }

    /** Where the cutscene camera is now. */
    public Location camera() {
        return camera.clone();
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
