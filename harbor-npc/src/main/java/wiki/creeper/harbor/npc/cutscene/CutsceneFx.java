package wiki.creeper.harbor.npc.cutscene;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.api.StoryFx;
import wiki.creeper.harbor.npc.api.event.CutsceneCueEvent;
import wiki.creeper.harbor.npc.content.CutsceneDef;
import wiki.creeper.harbor.npc.content.CutsceneLook;
import wiki.creeper.harbor.npc.content.Spot;
import wiki.creeper.harbor.npc.logic.CameraPlan;

/**
 * Shader look of a playing cutscene (shared page story block, {@link StoryFx#CUT}/{@link
 * StoryFx#GRADE}): letterbox bars slide in, the scene fades or wipes in, a color grade with grain
 * and vignette while it plays, a transition out before the end and back in after the restore.
 * Viewers with shader effects off get the cutscene as before. Main thread only.
 */
final class CutsceneFx {

    /** Letterbox slide length (ticks, proposed). */
    private static final int BARS_IN = 16;

    private static final int BARS_OUT = 12;

    /** Fade out rows hold the covered screen this long past the transition (ticks). */
    private static final int HOLD = 6;

    private final HarborApi api;

    CutsceneFx(HarborApi api) {
        this.api = api;
    }

    /** Playback started (the player is at the camera now). */
    void begin(Playback pb) {
        FxService.View v = api.fx().view(pb.player, FxOption.STORY);
        if (v == null) {
            return;
        }
        CutsceneLook look = pb.def.look();
        boolean graded = look.grade() >= 0;
        v.set(
                StoryFx.CUT,
                StoryFx.cut(
                        look.letterbox(),
                        look.grain(),
                        look.vignette(),
                        graded ? look.gradeStrength() : 0));
        v.set(StoryFx.GRADE, graded ? FxShared.rgb565(look.grade()) : 0);
        Location at = Worlds.eye(pb.player);
        if (look.letterbox()) {
            v.effect(screen(StoryFx.K_BARS, 0, at, BARS_IN, 0));
        }
        if (look.fadeIn() > 0) {
            int style = look.wipe() ? StoryFx.WIPE_IN : StoryFx.FADE_IN;
            v.effect(screen(StoryFx.K_FADE, style, at, look.fadeIn(), look.fadeColor()));
        }
    }

    /** Every tick t of the playback: cues and the transition out. */
    void step(Playback pb, int t) {
        CutsceneLook look = pb.def.look();
        while (pb.cueIndex < look.cues().size() && look.cues().get(pb.cueIndex).t() <= t) {
            cue(pb, look.cues().get(pb.cueIndex++), t);
            if (pb.finished) {
                return;
            }
        }
        if (look.fadeOut() > 0 && t == Math.max(1, pb.def.duration() - look.fadeOut())) {
            FxService.View v = api.fx().view(pb.player, FxOption.STORY);
            if (v != null) {
                int style = look.wipe() ? StoryFx.WIPE_OUT : StoryFx.FADE_OUT;
                v.effect(
                        screen(
                                StoryFx.K_FADE,
                                style,
                                Worlds.eye(pb.player),
                                look.fadeOut() + HOLD,
                                look.fadeColor()));
            }
        }
    }

    /** Playback ended (restored, skipped or cancelled): clear the look and transition back in. */
    void finish(Playback pb) {
        Player player = pb.player;
        if (!player.isOnline()) {
            return;
        }
        // Stop only our own foley on skips, disconnects or cancellation.
        if (pb.tick <= pb.def.duration()) {
            pb.def.sounds().stream()
                    .limit(pb.soundIndex)
                    .map(CutsceneDef.SoundCue::sound)
                    .filter(key -> key.startsWith("harbor_cinema:"))
                    .distinct()
                    .forEach(
                            key ->
                                    player.stopSound(
                                            net.kyori.adventure.sound.SoundStop.named(
                                                    net.kyori.adventure.key.Key.key(key))));
        }
        FxService.View v = api.fx().view(player, FxOption.STORY);
        if (v == null) {
            return;
        }
        v.set(StoryFx.CUT, 0);
        v.set(StoryFx.GRADE, 0);
        CutsceneLook look = pb.def.look();
        Location at = Worlds.eye(player);
        if (look.letterbox()) {
            v.effect(screen(StoryFx.K_BARS, 1, at, BARS_OUT, 0));
        }
        if (look.fadeIn() == 0 && look.fadeOut() == 0) {
            return;
        }
        int ticks = Math.max(look.fadeIn(), 8);
        int style = look.wipe() ? StoryFx.WIPE_IN : StoryFx.FADE_IN;
        v.effect(screen(StoryFx.K_FADE, style, at, ticks, look.fadeColor()));
    }

    private void cue(Playback pb, CutsceneLook.Cue cue, int t) {
        Player player = pb.player;
        // The display's server location is already at the end of its interpolation.
        Location eye =
                CutsceneTicker.location(
                        player.getWorld(), CameraPlan.viewAt(pb.moves, pb.moveIndex, t));
        switch (cue.cue()) {
            case CutsceneLook.FLASH -> {
                FxService.View v = api.fx().view(player, FxOption.STORY);
                if (v != null) {
                    v.effect(screen(StoryFx.K_FADE, StoryFx.FLASH, eye, cue.ticks(), cue.color()));
                }
            }
            case CutsceneLook.IMPACT -> {
                FxService.View v = api.fx().view(player, FxOption.STORY);
                if (v != null) {
                    Location ahead = eye.clone().add(eye.getDirection().multiply(8));
                    v.effect(
                            new FxService.Effect(
                                    FxShared.K_IMPACT,
                                    0,
                                    ahead,
                                    1,
                                    0,
                                    0,
                                    cue.ticks(),
                                    cue.color()));
                }
            }
            case CutsceneLook.SHOCK, CutsceneLook.PILLAR -> {
                FxService.View v = api.fx().view(player, FxOption.STORY);
                Spot pos = cue.pos();
                if (v != null && pos != null) {
                    Location at = new Location(eye.getWorld(), pos.x(), pos.y(), pos.z());
                    boolean pillar = cue.cue().equals(CutsceneLook.PILLAR);
                    v.effect(
                            new FxService.Effect(
                                    pillar ? FxShared.K_PILLAR : FxShared.K_SHOCK,
                                    pillar ? FxShared.PILLAR_RISE : 0,
                                    at,
                                    cue.size(),
                                    pillar ? cue.height() : 0,
                                    0,
                                    cue.ticks(),
                                    cue.color()));
                }
            }
            default ->
                    Bukkit.getPluginManager()
                            .callEvent(new CutsceneCueEvent(player, pb.def.id(), cue.cue(), eye));
        }
    }

    private static FxService.Effect screen(int kind, int style, Location at, int ticks, int rgb) {
        return new FxService.Effect(kind, style, at, 1, 0, 0, ticks, rgb);
    }
}
