package wiki.creeper.harbor.core.api;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.AmbienceDef;
import wiki.creeper.harbor.common.content.type.AmbienceShader;
import wiki.creeper.harbor.common.fx.AmbienceLook;
import wiki.creeper.harbor.common.fx.AmbienceSlots;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Region ambience on the shared shader page (block {@link FxShared#AMB_BASE}, {@link
 * AmbienceSlots}): the caller (World region ambience, the lobby look of Core) hands over each
 * player's look every pulse, and this eases the shown look toward it every tick (colors and
 * densities glide, the style crossfades by a progress the shader eases), so entering, leaving and
 * time-of-day phases change smoothly. Leaving fades the look out and then clears the block (which
 * lets Core switch the post effect off when nothing else draws). Players with shader effects off
 * get nothing (their block is cleared once they turn them on again outside a region). Main thread
 * only.
 */
public final class AmbienceFx {

    /** What one player's block shows and where it is heading. */
    private static final class Shown {
        double[] look;
        double[] target;
        int style;
        int prev;
        double progress = 1;
        int blend = AmbienceShader.DEFAULT_BLEND;
        int day;
        boolean leaving;
        boolean dirty = true;

        Shown(double[] look) {
            this.look = look;
            this.target = look.clone();
        }
    }

    private final Tasks tasks;
    private final FxService fx;
    private final Map<UUID, Shown> shown = new HashMap<>();

    public AmbienceFx(Tasks tasks, FxService fx) {
        this.tasks = tasks;
        this.fx = fx;
    }

    public void start() {
        var _ = tasks.timer(1, 1, this::tick);
    }

    /**
     * The player's bus for the ambience block, or null when they have shader effects off or turned
     * every look option it feeds (sky, fog, water, particles, light shafts) off in /설정.
     */
    private FxService.@Nullable View view(Player player) {
        return (fx.options(player) & FxOption.AMBIENCE_BITS) != 0 ? fx.view(player) : null;
    }

    /**
     * The player is in a region with this ambience at the given overworld time.
     *
     * @return true when the player sees the shader look (particles may then be reduced)
     */
    public boolean update(Player player, AmbienceDef def, long time) {
        AmbienceShader sh = def.shader();
        AmbienceShader.Style style = sh == null ? null : sh.style();
        if (sh == null || style == null) {
            leave(player);
            return false;
        }
        if (view(player) == null) {
            // Shader effects off: whatever the block held stays invisible; fade it out later
            leave(player);
            return false;
        }
        double[] target = AmbienceLook.resolve(def, time);
        Shown s = shown.get(player.getUniqueId());
        if (s == null) {
            s = new Shown(AmbienceLook.hidden(target));
            s.progress = 0;
            shown.put(player.getUniqueId(), s);
        }
        if (s.style != style.id()) {
            s.prev = s.style;
            s.style = style.id();
            s.progress = 0;
        }
        s.blend = sh.blendTicks();
        s.target = target;
        s.leaving = false;
        s.day = (int) Math.floorMod(time - player.getWorld().getGameTime(), 24000L);
        s.dirty = true;
        return true;
    }

    /** The player left the region (or its look is off): fade out, then clear the block. */
    public void leave(Player player) {
        Shown s = shown.get(player.getUniqueId());
        if (s == null || s.leaving) {
            return;
        }
        s.leaving = true;
        s.target = AmbienceLook.hidden(s.look);
        if (s.style != 0) {
            s.prev = s.style;
            s.style = 0;
            s.progress = 0;
        }
        s.dirty = true;
    }

    public void quit(UUID player) {
        shown.remove(player);
    }

    /** Clears every block (plugin disable). */
    public void stop() {
        for (UUID id : shown.keySet()) {
            Player p = Bukkit.getPlayer(id);
            FxService.@Nullable View view = p == null ? null : view(p);
            if (view != null) {
                view.clear(FxShared.AMB_BASE, FxShared.AMB_SIZE);
            }
        }
        shown.clear();
    }

    private void tick() {
        for (Iterator<Map.Entry<UUID, Shown>> it = shown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Shown> e = it.next();
            Shown s = e.getValue();
            Player player = Bukkit.getPlayer(e.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            boolean moving = AmbienceLook.step(s.look, s.target, AmbienceLook.rate(s.blend));
            if (s.progress < 1) {
                s.progress = Math.min(1, s.progress + 1.0 / s.blend);
                moving = true;
            }
            if (!moving && !s.dirty) {
                continue;
            }
            FxService.@Nullable View view = view(player);
            if (view == null) {
                // Off for now: try again next tick (a leaving block still has to be cleared)
                continue;
            }
            if (s.leaving && !moving) {
                view.clear(FxShared.AMB_BASE, FxShared.AMB_SIZE);
                it.remove();
                continue;
            }
            write(view, s);
            s.dirty = moving;
        }
    }

    private static void write(FxService.View view, Shown s) {
        int[] v = AmbienceLook.encode(s.look, s.style, s.prev, s.progress, s.day);
        for (int i = 0; i < v.length; i++) {
            view.set(FxShared.AMB_BASE + i, v[i]);
        }
    }
}
