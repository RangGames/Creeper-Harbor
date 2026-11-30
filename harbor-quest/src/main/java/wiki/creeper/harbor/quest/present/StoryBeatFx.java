package wiki.creeper.harbor.quest.present;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.api.CutsceneService;
import wiki.creeper.harbor.npc.api.StoryFx;
import wiki.creeper.harbor.quest.api.event.ChapterCompletedEvent;
import wiki.creeper.harbor.quest.api.event.ChroniclePieceEvent;
import wiki.creeper.harbor.quest.content.StoryFxRules;

/**
 * Story beats on the shared shader page: a chapter clear or a found chronicle piece adds a short
 * celebration screen moment (rays behind the title, sparkles, title-safe vignette) and a sparkle
 * burst around the player, on top of the existing title and sound (which stay the plain fallback
 * for viewers with shader effects off). Skipped during a cutscene. Main thread only.
 */
public final class StoryBeatFx implements Listener {

    private final HarborApi api;
    private final CutsceneService cutscenes;

    public StoryBeatFx(HarborApi api, CutsceneService cutscenes) {
        this.api = api;
        this.cutscenes = cutscenes;
    }

    @EventHandler
    public void onChapter(ChapterCompletedEvent event) {
        beat(Bukkit.getPlayer(event.player()), rules().chapter(), 0);
    }

    @EventHandler
    public void onPiece(ChroniclePieceEvent event) {
        beat(Bukkit.getPlayer(event.player()), rules().chronicle(), 1);
    }

    private StoryFxRules rules() {
        return api.content().snapshot().single(StoryFxRules.TYPE);
    }

    private void beat(@Nullable Player player, StoryFxRules.Beat beat, int style) {
        if (player == null || !beat.enabled() || cutscenes.isPlaying(player)) {
            return;
        }
        FxService.View v = api.fx().view(player, FxOption.STORY);
        if (v == null) {
            return;
        }
        v.effect(
                new FxService.Effect(
                        StoryFx.K_BEAT,
                        style,
                        java.util.Objects.requireNonNull(player.getEyeLocation()),
                        1,
                        0,
                        0,
                        beat.ticks(),
                        beat.color()));
        v.effect(
                new FxService.Effect(
                        FxShared.K_SPARK,
                        0,
                        java.util.Objects.requireNonNull(player.getLocation()).add(0, 1, 0),
                        1.6,
                        0,
                        0,
                        30,
                        beat.color()));
    }
}
