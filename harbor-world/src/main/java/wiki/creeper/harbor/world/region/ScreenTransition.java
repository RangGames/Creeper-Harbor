package wiki.creeper.harbor.world.region;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.world.WorldKit;

/**
 * Screen transition of a place move (proposed): a slanted wipe covers the screen before the move
 * and sweeps off after arrival. Uses the story screen fade of the shared shader page (kind {@code
 * K_STORY_FIRST}, the same rows cutscenes use), so players with story effects off in /설정 or shader
 * effects off simply move without it. Main thread only.
 */
final class ScreenTransition {

    /**
     * Story screen fade kind and its wipe styles (mirrors Harbor-Npc StoryFx and fx_story.glsl).
     */
    private static final int K_FADE = FxShared.K_STORY_FIRST;

    private static final int WIPE_IN = 2;
    private static final int WIPE_OUT = 3;

    /** Ticks the wipe takes to cover the screen; the move starts then. */
    static final int COVER_TICKS = 12;

    /**
     * How long the covered screen is held after the cover (ticks, sent as the row's aux): long
     * enough for a server switch to begin. An uncover row replaces it at once (the youngest screen
     * row wins).
     */
    private static final int HOLD_TICKS = 60;

    /** Ticks the wipe takes to uncover the screen on arrival. */
    private static final int UNCOVER_TICKS = 16;

    /** Deep sea blue of the wipe. */
    private static final int COLOR = 0x0B1C2A;

    private final WorldKit kit;

    ScreenTransition(WorldKit kit) {
        this.kit = kit;
    }

    /**
     * Starts covering the screen.
     *
     * @return false if the player does not see it (no shader or story effects off): move at once
     */
    boolean cover(Player player) {
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v == null) {
            return false;
        }
        v.effect(row(WIPE_OUT, WorldKit.loc(player), COVER_TICKS + HOLD_TICKS, HOLD_TICKS));
        return true;
    }

    /**
     * Covers the screen at once (arrival from another server: the client dropped the cover with the
     * old server's effects; this keeps the arrival point hidden until the uncover).
     */
    void coverNow(Player player) {
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v != null) {
            v.effect(row(WIPE_OUT, WorldKit.loc(player), 1 + HOLD_TICKS, HOLD_TICKS));
        }
    }

    /** Sweeps the cover off (after arrival, or when the move failed). */
    void uncover(Player player) {
        if (!player.isOnline()) {
            return;
        }
        FxService.View v = kit.api().fx().view(player, FxOption.STORY);
        if (v != null) {
            v.effect(row(WIPE_IN, WorldKit.loc(player), UNCOVER_TICKS, 0));
        }
    }

    private static FxService.Effect row(int style, Location at, int ticks, int hold) {
        return new FxService.Effect(K_FADE, style, at, 1, hold, 0, ticks, COLOR);
    }
}
