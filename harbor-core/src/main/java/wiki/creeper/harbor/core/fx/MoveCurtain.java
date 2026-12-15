package wiki.creeper.harbor.core.fx;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;

/**
 * Core's {@link FxService.Curtain} (proposed). Uses the story screen fade rows of the shared page
 * (kind {@code K_STORY_FIRST}, the rows cutscenes use, see fx_story.glsl): a wipe out row covers, a
 * wipe in row (the youngest screen row wins) sweeps the cover off. Every world change and join ends
 * in a reveal, so moves made by other plugins get the sweep too. Main thread only.
 */
final class MoveCurtain implements FxService.Curtain, Listener {

    private static final int K_FADE = FxShared.K_STORY_FIRST;
    private static final int WIPE_IN = 2;
    private static final int WIPE_OUT = 3;

    /** Ticks the wipe takes to cover the screen; the move starts then. */
    private static final int COVER_TICKS = 12;

    /**
     * How long the covered screen is held after the cover (ticks, sent as the row's aux): long
     * enough for a server switch to begin.
     */
    private static final int HOLD_TICKS = 60;

    /** Ticks the wipe takes to uncover the screen. */
    private static final int UNCOVER_TICKS = 16;

    /**
     * Ticks between a teleport and the reveal: a world change drops the viewer's effect rows and
     * puts the post effect on again on the next tick.
     */
    private static final long REVEAL_DELAY = 3;

    /**
     * Ticks between a join and its reveal: an arrival teleport (World ServerRouter) usually comes
     * within this and holds the cover until it is done.
     */
    private static final long JOIN_REVEAL_DELAY = 10;

    /**
     * Deep sea blue of the wipe. The pack's panorama (the background of the client's loading
     * screens) is drawn so that it ends up in this colour under the menu dim (panorama.fsh).
     */
    private static final int COLOR = 0x0B1C2A;

    private final Plugin plugin;
    private final FxService fx;

    /** Tick a cover started, per covered player. */
    private final Map<UUID, Integer> coveredAt = new HashMap<>();

    private final Map<UUID, BukkitTask> reveals = new HashMap<>();

    MoveCurtain(Plugin plugin, FxService fx) {
        this.plugin = plugin;
        this.fx = fx;
    }

    @Override
    public int cover(Player player) {
        int now = Bukkit.getCurrentTick();
        Integer at = coveredAt.get(player.getUniqueId());
        if (at != null && now - at < COVER_TICKS + HOLD_TICKS) {
            return Math.max(0, at + COVER_TICKS - now);
        }
        FxService.View v = fx.view(player, FxOption.STORY);
        if (v == null) {
            return 0;
        }
        cancelReveal(player.getUniqueId());
        v.effect(row(WIPE_OUT, player, COVER_TICKS + HOLD_TICKS, HOLD_TICKS));
        coveredAt.put(player.getUniqueId(), now);
        return COVER_TICKS;
    }

    @Override
    public void hold(Player player) {
        cancelReveal(player.getUniqueId());
        FxService.View v = fx.view(player, FxOption.STORY);
        if (v == null) {
            return;
        }
        v.effect(row(WIPE_OUT, player, 1 + HOLD_TICKS, HOLD_TICKS));
        coveredAt.put(player.getUniqueId(), Bukkit.getCurrentTick() - COVER_TICKS);
    }

    @Override
    public void reveal(Player player) {
        revealLater(player, REVEAL_DELAY);
    }

    private void revealLater(Player player, long delay) {
        UUID uuid = player.getUniqueId();
        cancelReveal(uuid);
        reveals.put(
                uuid,
                Bukkit.getScheduler()
                        .runTaskLater(
                                plugin,
                                () -> {
                                    reveals.remove(uuid);
                                    coveredAt.remove(uuid);
                                    if (!player.isOnline()) {
                                        return;
                                    }
                                    FxService.View v = fx.view(player, FxOption.STORY);
                                    if (v != null) {
                                        v.effect(row(WIPE_IN, player, UNCOVER_TICKS, 0));
                                    }
                                },
                                delay));
    }

    private void cancelReveal(UUID uuid) {
        BukkitTask t = reveals.remove(uuid);
        if (t != null) {
            t.cancel();
        }
    }

    private static FxService.Effect row(int style, Player player, int ticks, int hold) {
        return new FxService.Effect(
                K_FADE,
                style,
                Objects.requireNonNull(player.getLocation()),
                1,
                hold,
                0,
                ticks,
                COLOR);
    }

    /** Any world change ends in a sweep (also moves that were not covered first). */
    @EventHandler(priority = EventPriority.MONITOR)
    void onWorld(PlayerChangedWorldEvent event) {
        reveal(event.getPlayer());
    }

    /** A join (from the title screen or another server) starts covered and sweeps open. */
    @EventHandler(priority = EventPriority.MONITOR)
    void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        hold(player);
        revealLater(player, JOIN_REVEAL_DELAY);
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        cancelReveal(uuid);
        coveredAt.remove(uuid);
    }
}
