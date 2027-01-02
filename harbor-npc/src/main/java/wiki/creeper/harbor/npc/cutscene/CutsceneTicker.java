package wiki.creeper.harbor.npc.cutscene;

import java.time.Duration;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.npc.NpcKeys;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.content.CutsceneDef;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.Spot;
import wiki.creeper.harbor.npc.entity.MannequinBody;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.CameraPlan;

/** Per-tick playback of a cutscene: camera, actors, lines, titles, and sounds. */
final class CutsceneTicker {

    private final Plugin plugin;
    private final HarborApi api;
    private final NpcManager npcs;
    private final CutsceneFx fx;

    CutsceneTicker(Plugin plugin, HarborApi api, NpcManager npcs) {
        this.plugin = plugin;
        this.api = api;
        this.npcs = npcs;
        this.fx = new CutsceneFx(api);
    }

    private NpcBalance balance() {
        return new NpcBalance(api.content().snapshot().single(Balance.TYPE));
    }

    static Location location(World world, Spot spot) {
        return new Location(world, spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
    }

    CutsceneFx fx() {
        return fx;
    }

    /** Hold the same frame until the viewer can follow it. Never spin teleports each tick. */
    private boolean attached(Playback pb, ItemDisplay camera, int t) {
        if (t < pb.attachAfter) {
            return true; // CameraPlan already holds the landing frame after a hard cut.
        }
        Player player = pb.player;
        var action =
                pb.tracking.next(
                        camera.getTrackedBy().contains(player),
                        camera.equals(player.getSpectatorTarget()));
        return switch (action) {
            case ADVANCE -> true;
            case WAIT -> false;
            case TIMEOUT -> {
                plugin.getSLF4JLogger()
                        .warn("컷씬 카메라 연결 대기 시간 초과 ({} {})", player.getName(), pb.def.id());
                var handle = pb.handle;
                if (handle != null) handle.cancel();
                yield false;
            }
            case RECENTER, ATTACH -> {
                reconnect(pb, camera, action);
                // Confirm the new target on the next tick before moving the camera.
                yield false;
            }
        };
    }

    private void reconnect(Playback pb, ItemDisplay camera, CameraTracking.Action action) {
        Player player = pb.player;
        pb.changingTarget = true;
        try {
            if (player.getSpectatorTarget() != null) {
                player.setSpectatorTarget(null);
            }
            if (pb.finished) return;
            if (action == CameraTracking.Action.RECENTER) {
                if (!player.teleport(camera.getLocation())) {
                    throw new IllegalStateException("컷씬 카메라 위치 복구 실패");
                }
            } else {
                player.setSpectatorTarget(camera);
            }
        } finally {
            pb.changingTarget = false;
        }
    }

    /** Advances one tick (camera · actors · lines · titles · sounds). */
    void step(Playback pb) {
        int t = pb.tick;
        Player player = pb.player;
        CutsceneDef def = pb.def;
        ItemDisplay camera = pb.camera;
        if (camera == null
                || !camera.isValid()
                || player.getGameMode() != GameMode.SPECTATOR
                || !player.getWorld().equals(camera.getWorld())) {
            throw new IllegalStateException("컷씬 카메라 또는 관전 상태가 유효하지 않습니다");
        }
        World world = camera.getWorld();
        if (!attached(pb, camera, t) || pb.finished) {
            return;
        }
        pb.tick++;
        // Send interpolation metadata one tick before each move.
        while (pb.moveIndex < pb.moves.size() && pb.moves.get(pb.moveIndex).tick() <= t) {
            CameraPlan.Move move = pb.moves.get(pb.moveIndex);
            Location target = location(world, move.target());
            if (move.duration() == 0) {
                cut(pb, camera, target, t);
            } else if (!camera.teleport(target)) {
                throw new IllegalStateException("컷씬 카메라 이동 실패");
            }
            if (pb.finished) {
                return;
            }
            pb.moveIndex++;
        }
        if (pb.moveIndex < pb.moves.size() && pb.moves.get(pb.moveIndex).tick() == t + 1) {
            camera.setTeleportDuration(Math.clamp(pb.moves.get(pb.moveIndex).duration(), 0, 59));
        }
        // actor paths (interpolated every tick)
        for (CutsceneDef.Actor actor : def.actors()) {
            MannequinBody body = pb.actors.get(actor.id());
            if (body != null && actor.path().size() > 1 && t <= actor.path().getLast().t()) {
                body.moveTo(location(world, CameraPlan.at(actor.path(), t)));
            }
        }
        // line holograms stay above their (possibly moving) speaker
        pb.lineOwners.forEach((display, body) -> display.teleport(above(body)));
        // lines
        while (pb.lineIndex < def.lines().size() && def.lines().get(pb.lineIndex).t() <= t) {
            line(pb, def.lines().get(pb.lineIndex++), t);
        }
        if (pb.subtitle != null) {
            if (t >= pb.subtitleUntil) {
                pb.subtitle = null;
                api.ui().actionBar(player, Component.empty());
            } else if ((pb.subtitleUntil - t) % 40 == 0) {
                api.ui()
                        .actionBar(
                                player,
                                pb.subtitle); // the action bar fades after a few seconds, so resend
            }
        }
        pb.lineDisplays
                .entrySet()
                .removeIf(
                        e -> {
                            if (t >= e.getValue()) {
                                e.getKey().remove();
                                pb.entities.remove(e.getKey());
                                pb.lineOwners.remove(e.getKey());
                                return true;
                            }
                            return false;
                        });
        // titles
        while (pb.titleIndex < def.titles().size() && def.titles().get(pb.titleIndex).t() <= t) {
            CutsceneDef.TitleCue cue = def.titles().get(pb.titleIndex++);
            String sub = cue.subtitle();
            api.ui()
                    .title(
                            player,
                            api.messages().get(cue.title()),
                            sub == null ? Component.empty() : api.messages().get(sub),
                            Duration.ofMillis(cue.fadeIn() * 50L),
                            Duration.ofMillis(cue.stay() * 50L),
                            Duration.ofMillis(cue.fadeOut() * 50L));
        }
        fx.step(pb, t);
        if (pb.finished) {
            return;
        }
        // sounds
        while (pb.soundIndex < def.sounds().size() && def.sounds().get(pb.soundIndex).t() <= t) {
            CutsceneDef.SoundCue cue = def.sounds().get(pb.soundIndex++);
            // A player without the cinema pack still hears the original vanilla cues.
            if (cue.sound().startsWith("harbor_cinema:")
                    && !HarborSounds.available(api.content().snapshot(), cue.sound())) continue;
            if (!SoundPreferences.current(player.getUniqueId()).accepts(cue.sound())) continue;
            // The spectator stays at the start of the shot. Use the tracked camera as the
            // emitter so the viewer can still hear a cue after a long pan or a hard cut.
            HarborSounds.resolve(
                            api.content().snapshot(),
                            cue.sound(),
                            HarborSounds.Options.DEFAULT
                                    .withVolume(cue.volume())
                                    .withPitch(cue.pitch()))
                    .ifPresent(sound -> player.playSound(sound, camera));
        }
    }

    private void line(Playback pb, CutsceneDef.Line line, int t) {
        Player player = pb.player;
        Component text =
                api.messages().get(line.text(), Placeholder.unparsed("player", player.getName()));
        String actorId = line.actor();
        Component subtitle;
        if (actorId == null) {
            subtitle =
                    api.messages()
                            .get("npc.cutscene.narration", Placeholder.component("text", text));
        } else {
            Component name = actorName(pb.def, actorId, player);
            subtitle =
                    api.messages()
                            .get(
                                    "npc.cutscene.subtitle",
                                    Placeholder.component("name", name),
                                    Placeholder.component("text", text));
            MannequinBody body = pb.actors.get(actorId);
            if (body != null) {
                // a new line replaces the speaker's previous hologram instead of stacking on it
                pb.lineOwners
                        .entrySet()
                        .removeIf(
                                e -> {
                                    if (e.getValue() != body) {
                                        return false;
                                    }
                                    e.getKey().remove();
                                    pb.entities.remove(e.getKey());
                                    pb.lineDisplays.remove(e.getKey());
                                    return true;
                                });
            }
            if (body != null
                    && balance().cutsceneLineHolograms()
                    && pb.entities.size() < balance().cutsceneMaxEntities()) {
                Location above = above(body);
                TextDisplay display =
                        above.getWorld()
                                .spawn(
                                        above,
                                        TextDisplay.class,
                                        d -> {
                                            d.setPersistent(false);
                                            d.setVisibleByDefault(false);
                                            d.setTeleportDuration(2);
                                            d.setBillboard(Display.Billboard.CENTER);
                                            d.setBrightness(new Display.Brightness(15, 15));
                                            d.text(text);
                                            d.setLineWidth(200);
                                            NpcKeys.tag(
                                                    d, NpcKeys.CUTSCENE, pb.def.id().toString());
                                        });
                player.showEntity(plugin, display);
                pb.entities.add(display);
                pb.lineDisplays.put(display, t + line.ticks());
                pb.lineOwners.put(display, body);
            }
        }
        pb.subtitle = subtitle;
        pb.subtitleUntil = t + line.ticks();
        api.ui().actionBar(player, subtitle);
    }

    /** Hologram spot over an actor's head (lower when crouching). */
    private static Location above(MannequinBody body) {
        double height = body.entity().getPose() == org.bukkit.entity.Pose.SNEAKING ? 1.9 : 2.2;
        return Worlds.loc(body.entity()).add(0, height, 0);
    }

    /**
     * A cut further than the entity tracking range: the client would lose the camera entity and the
     * view would freeze where it was. Release the view, bring the viewer to the new spot with the
     * camera, and lock it again a few ticks later once the client has the camera there.
     */
    private void cut(Playback pb, ItemDisplay camera, Location target, int t) {
        Player player = pb.player;
        pb.changingTarget = true;
        try {
            player.setSpectatorTarget(null);
        } finally {
            pb.changingTarget = false;
        }
        camera.setTeleportDuration(0);
        if (!camera.teleport(target) || !player.teleport(target)) {
            throw new IllegalStateException("컷씬 장면 전환 실패");
        }
        pb.attachAfter = t + CameraPlan.REATTACH_TICKS;
    }

    private Component actorName(CutsceneDef def, String actorId, Player viewer) {
        Optional<CutsceneDef.Actor> actor = def.actor(actorId);
        if (actor.isPresent()) {
            String name = actor.get().name();
            if (name != null) {
                return MiniMessage.miniMessage().deserialize(name);
            }
            wiki.creeper.harbor.common.id.NpcId npc = actor.get().npc();
            if (npc != null) {
                return npcs.displayName(viewer, npc);
            }
        }
        return Component.text(actorId);
    }
}
