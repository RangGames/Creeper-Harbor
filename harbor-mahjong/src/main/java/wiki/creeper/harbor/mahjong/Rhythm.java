package wiki.creeper.harbor.mahjong;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.MessageService;

/** Lobby rhythm game using the table camera and a separate full-screen post effect. */
final class Rhythm implements Listener {
    // Proposed limit on simultaneous solo camera boards.
    private static final int MAX_VIEWS = 16;
    private static final Key POST = Key.key("harbor", "rhythm");
    private final CompletableFuture<List<RhythmTrack>> library;
    private static final HarborSounds.Options AUDIO =
            HarborSounds.Options.DEFAULT.withSource(Sound.Source.RECORD).withVolume(.78f);

    private static final class View extends CameraSeat {
        RhythmGame game;
        final List<RhythmTrack> tracks;
        int held, serial;
        boolean mutedLobby;
        final TideCamera link = new TideCamera();
        final RhythmSeat seat = new RhythmSeat();
        boolean attaching, ready, started;
        int delay = 3;
        int lag;
        long origin;
        final byte[] first = new byte[RhythmGame.FRAME_SIZE];
        final byte[] second = new byte[RhythmGame.FRAME_SIZE];
        byte @Nullable [] shown;

        View(int slot, List<RhythmTrack> tracks) {
            super(slot, POST);
            this.tracks = tracks;
            game = new RhythmGame(tracks.getFirst(), 1);
        }

        int elapsed() {
            return started
                    ? Math.clamp((System.nanoTime() - origin) / 1000000L, 0, game.track.length())
                    : 0;
        }
    }

    private final Plugin plugin;
    private final MessageService msg;
    private final Board board;
    private final Tables tables;
    private final Seating seating;

    private final Map<UUID, View> views = new HashMap<>();
    private long now;

    Rhythm(
            Plugin plugin,
            MessageService msg,
            Board board,
            Tables tables,
            Seating seating,
            CompletableFuture<List<RhythmTrack>> library) {
        this.library = library;
        this.plugin = plugin;
        this.msg = msg;
        this.board = board;
        this.tables = tables;
        this.seating = seating;
    }

    LiteralCommandNode<CommandSourceStack> register(Commands commands) {
        var cmd =
                Commands.literal("리듬")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.tide"))
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) open(p);
                                    return 1;
                                })
                        .then(
                                Commands.literal("나가기")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player p) leave(p, true);
                                                    return 1;
                                                }))
                        .build();
        commands.register(cmd, "Tide Beat", List.of("ddr", "rhythm"));
        return cmd;
    }

    boolean playing(Player p) {
        return views.containsKey(p.getUniqueId());
    }

    private void open(Player p) {
        UUID id = p.getUniqueId();
        if (views.containsKey(id)) return;
        var tracks = library.getNow(List.of());
        if (tracks.isEmpty() || HarborSounds.resolve(tracks.getFirst().sound(), AUDIO).isEmpty()) {
            msg.send(p, "islet.unavailable");
            return;
        }
        if (tables.seated(id) || seating.pending(p)) {
            msg.send(p, "islet.unavailable");
            return;
        }
        if (views.size() >= MAX_VIEWS) {
            msg.send(p, "islet.unavailable");
            return;
        }
        int slot = board.claim();
        if (slot < 0) {
            msg.send(p, "islet.unavailable");
            return;
        }
        View v = new View(slot, tracks);
        views.put(id, v);
        tables.puzzleSeat(id, true);
        try {
            seating.enter(p, v);
            if (v.camera == null) {
                leave(p, false);
                msg.send(p, "islet.unavailable");
                return;
            }
            render(v);
            Harbor.api().guide(p, GuideTopic.RHYTHM);
        } catch (RuntimeException ex) {
            leave(p, true);
            throw ex;
        }
    }

    private void render(View v) {
        int ms = v.elapsed();
        v.game.advance(ms == v.game.track.length() ? ms : Math.max(0, ms - v.lag));
        byte[] data = (v.serial & 1) == 0 ? v.first : v.second;
        v.game.frame(ms, !v.started, ++v.serial, data);
        board.write(v.slot, v.shown, data);
        v.shown = data;
    }

    private static int mask(Input in) {
        return (in.isForward() ? TideKeys.UP : 0)
                | (in.isLeft() ? TideKeys.LEFT : 0)
                | (in.isBackward() ? TideKeys.DOWN : 0)
                | (in.isRight() ? TideKeys.RIGHT : 0)
                | (in.isJump() ? TideKeys.MENU : 0);
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        Player p = event.getPlayer();
        View v = views.get(p.getUniqueId());
        if (v == null) return;
        Input in = event.getInput();
        if (in.isSneak()) {
            leave(p, true);
            return;
        }
        int current = mask(in);
        int edges = current & ~v.held;
        v.held = current;
        if (edges == 0) return;
        if (!v.started || v.game.finished) {
            if (!v.ready || v.delay > 0) return;
            int index =
                    RhythmGame.selection(
                            v.game.track.index(),
                            edges,
                            TideKeys.UP,
                            TideKeys.DOWN,
                            v.tracks.size());
            int level = RhythmGame.selection(v.game.level, edges, TideKeys.LEFT, TideKeys.RIGHT, 3);
            v.game = new RhythmGame(v.tracks.get(index), level);
            v.started = false;
            if ((edges & TideKeys.MENU) != 0) {
                if (HarborSounds.resolve(v.game.track.sound(), AUDIO).isEmpty()) {
                    msg.send(p, "islet.unavailable");
                    render(v);
                    return;
                }
                v.started = true;
                v.lag = Math.clamp(p.getPing(), 0, 200);
                HarborSounds.stop(p, "harbor:music.lobby");
                v.mutedLobby = true;
                v.origin = System.nanoTime();
                HarborSounds.play(p, v.game.track.sound(), AUDIO);
            }
        } else {
            if ((edges & 15) == 0) return;
            int ms = v.elapsed();
            v.game.press(edges, Math.max(0, ms - v.lag), ms);
        }
        render(v);
    }

    private boolean attach(Player p, View v) {
        var camera = v.camera;
        if (camera == null) return false;
        var step =
                v.link.step(
                        camera.getTrackedBy().contains(p), camera.equals(p.getSpectatorTarget()));
        v.ready = step == TideCamera.Step.READY;
        switch (step) {
            case READY -> {
                return true;
            }
            case WAIT -> {
                return false;
            }
            case EXIT -> {
                plugin.getSLF4JLogger()
                        .warn("Rhythm camera tracking timed out for {}", p.getName());
                leave(p, true);
                msg.send(p, "islet.unavailable");
            }
            case ATTACH -> {
                // The server can retain a target that the client has already discarded.
                v.attaching = true;
                try {
                    if (p.getSpectatorTarget() != null) p.setSpectatorTarget(null);
                    p.setSpectatorTarget(camera);
                    v.seat.attach(p, camera.getLocation());
                } catch (RuntimeException ex) {
                    plugin.getSLF4JLogger().warn("Could not attach rhythm seat", ex);
                    leave(p, true);
                    msg.send(p, "islet.unavailable");
                    return false;
                } finally {
                    v.attaching = false;
                }
                if (!v.started) v.held = mask(p.getCurrentInput());
                render(v);
            }
        }
        return false;
    }

    void tick() {
        now++;
        if (views.isEmpty()) return;
        for (var id : List.copyOf(views.keySet())) {
            Player p = Bukkit.getPlayer(id);
            View v = views.get(id);
            if (p == null || v == null) continue;
            if (v.camera == null || !v.camera.isValid()) {
                leave(p, true);
                continue;
            }
            if (!attach(p, v)) continue;
            if (v.delay > 0) {
                v.delay--;
                continue;
            }
            if (v.started && !v.game.finished) {
                if (now % 20 == 0) HarborSounds.stop(p, "harbor:music.lobby");
                if (now % 2 == 0) render(v);
            }
        }
    }

    private void leave(Player p, boolean teleport) {
        UUID id = p.getUniqueId();
        View v = views.remove(id);
        if (v == null) return;
        tables.puzzleSeat(id, false);
        try {
            try {
                v.seat.detach(p);
            } finally {
                seating.exit(p, v, teleport);
            }
            if (v.started) HarborSounds.stop(p, v.game.track.sound(), AUDIO);
            if (v.mutedLobby && teleport) {
                HarborSounds.stop(p, "harbor:music.lobby");
                HarborSounds.play(p, "harbor:music.lobby");
            }
        } finally {
            board.release(v.slot);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e) {
        leave(e.getPlayer(), true);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        for (UUID id : views.keySet()) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null) seating.hideFrom(e.getPlayer(), viewer);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void stop(PlayerStopSpectatingEntityEvent e) {
        View v = views.get(e.getPlayer().getUniqueId());
        if (v != null && !v.attaching) {
            e.setCancelled(true);
            if (e.getPlayer().isSneaking()) leave(e.getPlayer(), true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void teleport(PlayerTeleportEvent e) {
        View v = views.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) e.setCancelled(true);
        else if (!Board.WORLD.equals(e.getTo().getWorld().getName())) leave(e.getPlayer(), false);
    }

    // A player controlling the camera sends key changes, not free-flight movement.
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void drift(PlayerMoveEvent e) {
        if (e instanceof PlayerTeleportEvent) return;
        View v = views.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching || !v.ready) return;
        var camera = v.camera;
        if (camera == null || !camera.getWorld().equals(e.getTo().getWorld())) return;
        if (camera.getLocation().distanceSquared(e.getTo()) > 0.25 || e.getTo().getPitch() > -89f) {
            v.link.refresh();
            v.ready = false;
        }
    }

    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) leave(p, true);
    }
}
