package wiki.creeper.harbor.mahjong;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.MessageService;

/** Lobby puzzle using the table camera and a separate full-screen post effect. */
final class TidePuzzle implements Listener {
    // Proposed limit on simultaneous solo camera boards.
    private static final int MAX_VIEWS = 16;
    private static final Key POST = Key.key("harbor", "tide");
    private static final List<String> BUTTONS =
            List.of("keys", "up", "left", "right", "down", "undo", "reset");

    private static final class View extends CameraSeat {
        final TideGame game;
        final TideKeys keys = new TideKeys();
        boolean menu;
        final TideCamera link = new TideCamera();
        boolean attaching;
        boolean ready;
        long settleAt;
        int highlight;
        byte @Nullable [] shown;
        int delay = 3;
        long confirmUntil;
        long nextMove;

        View(int slot, TideGame game) {
            super(slot, POST);
            this.game = game;
        }
    }

    private final Plugin plugin;
    private final MessageService msg;
    private final Board board;
    private final Tables tables;
    private final Seating seating;
    private final NamespacedKey saveKey;
    private final Map<UUID, View> views = new HashMap<>();
    private long now;

    TidePuzzle(Plugin plugin, MessageService msg, Board board, Tables tables, Seating seating) {
        this.plugin = plugin;
        this.msg = msg;
        this.board = board;
        this.tables = tables;
        this.seating = seating;
        saveKey = new NamespacedKey(plugin, "tide_v1");
    }

    LiteralCommandNode<CommandSourceStack> register(Commands commands) {
        var cmd =
                Commands.literal("2048")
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
        commands.register(cmd, "항구의 밀물 퍼즐", List.of("밀물", "tide"));
        return cmd;
    }

    boolean playing(Player p) {
        return views.containsKey(p.getUniqueId());
    }

    private void open(Player p) {
        UUID id = p.getUniqueId();
        View existing = views.get(id);
        if (existing != null) {
            existing.link.refresh();
            existing.game.settle();
            show(p, existing);
            return;
        }
        if (tables.seated(id) || seating.pending(p)) {
            msg.send(p, "mahjong.already");
            return;
        }
        if (views.size() >= MAX_VIEWS) {
            msg.send(p, "tide.full");
            return;
        }
        int slot = board.claim();
        if (slot < 0) {
            msg.send(p, "tide.full");
            return;
        }
        var saved = p.getPersistentDataContainer().get(saveKey, PersistentDataType.INTEGER_ARRAY);
        View v = new View(slot, new TideGame(ThreadLocalRandom.current(), saved));
        views.put(id, v);
        tables.puzzleSeat(id, true);
        try {
            seating.enter(p, v);
            if (v.camera == null) {
                leave(p, false);
                msg.send(p, "tide.full");
                return;
            }
            paint(p, v);
            Harbor.api().guide(p, GuideTopic.TIDE);
        } catch (RuntimeException ex) {
            leave(p, true);
            throw ex;
        }
    }

    private void render(View v) {
        byte[] data = v.game.frame(v.menu ? 0 : 1 + v.highlight);
        board.write(v.slot, v.shown, data);
        v.shown = data;
    }

    private void paint(Player p, View v) {
        v.settleAt = now + 7;
        render(v);
        p.getPersistentDataContainer()
                .set(saveKey, PersistentDataType.INTEGER_ARRAY, v.game.save());
    }

    private ActionButton button(String id, int width) {
        return ActionButton.builder(msg.get("tide." + id))
                .width(width)
                .action(DialogAction.customClick(Key.key("tide", id), null))
                .build();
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
        View v = views.get(event.getPlayer().getUniqueId());
        if (v == null || v.menu || !v.ready || v.delay > 0) return;
        if (v.keys.press(mask(event.getInput()))) show(event.getPlayer(), v);
    }

    private void keyboard(Player p, View v) {
        v.keys.reset(mask(p.getCurrentInput()));
        v.menu = false;
        v.highlight = 0;
        v.confirmUntil = 0;
        render(v);
        p.sendActionBar(msg.get(v.game.won() ? "tide.won" : "tide.controls"));
    }

    private void show(Player p, View v) {
        if (!v.menu) {
            v.menu = true;
            v.keys.reset(0);
            render(v);
        }
        String key =
                v.confirmUntil > now
                        ? "confirm"
                        : v.game.over()
                                ? (v.game.canUndo() ? "over" : "end")
                                : v.game.won() ? "won" : "title";
        DialogBase base =
                DialogHeader.builder(msg.get("tide." + key))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .build();
        var buttons =
                BUTTONS.stream()
                        .map(
                                id ->
                                        button(
                                                id.equals("reset") && v.confirmUntil > now
                                                        ? "again"
                                                        : id,
                                                54))
                        .toList();
        p.showDialog(
                Dialog.create(
                        f ->
                                f.empty()
                                        .base(base)
                                        .type(
                                                DialogType.multiAction(buttons)
                                                        .columns(1)
                                                        .exitAction(button("exit", 112))
                                                        .build())));
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        Key key = event.getIdentifier();
        if (!key.namespace().equals("tide")
                || !(event.getCommonConnection() instanceof PlayerGameConnection c)) return;
        Player p = c.getPlayer();
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            View v = views.get(p.getUniqueId());
                            if (v != null && v.menu) input(p, key.value());
                        });
    }

    private static void sound(Player p, String name, float pitch) {
        p.playSound(
                Sound.sound(Key.key("minecraft", name), Sound.Source.MASTER, 0.55f, pitch),
                Sound.Emitter.self());
    }

    private void input(Player p, String action) {
        View v = views.get(p.getUniqueId());
        if (v == null || !p.isOnline()) return;
        if (action.equals("exit")) {
            leave(p, true);
            return;
        }
        if (action.equals("keys")) {
            p.closeDialog();
            keyboard(p, v);
            return;
        }
        if (action.equals("again")) {
            if (v.confirmUntil <= now) return;
            action = "reset";
        }
        if (!v.ready || v.delay != 0 || now < v.nextMove || !BUTTONS.contains(action)) return;
        TideGame g = v.game;
        boolean prompt = v.confirmUntil > now;
        boolean won = g.won();
        boolean over = g.over();
        int score = g.score();
        v.confirmUntil = 0;
        v.nextMove = now + 2;
        if (action.equals("reset")) {
            if (!prompt) {
                v.confirmUntil = now + 60;
                show(p, v);
                return;
            }
            g.reset();
        } else if (action.equals("undo")) {
            if (!g.undo()) {
                if (prompt) show(p, v);
                sound(p, "block.note_block.bass", 0.6f);
                return;
            }
        } else if (!g.move(TideGame.Direction.valueOf(action.toUpperCase(java.util.Locale.ROOT)))) {
            if (prompt) show(p, v);
            sound(p, "block.note_block.bass", 0.75f);
            return;
        }
        if (!v.menu)
            v.highlight =
                    switch (action) {
                        case "up" -> 1;
                        case "left" -> 2;
                        case "down" -> 3;
                        case "right" -> 4;
                        default -> 0;
                    };
        paint(p, v);
        if (prompt || over != g.over() || (v.menu && won != g.won())) show(p, v);
        else if (!v.menu && !won && g.won()) p.sendActionBar(msg.get("tide.won"));
        if (!won && g.won()) sound(p, "entity.player.levelup", 1.2f);
        else if (g.over()) sound(p, "block.note_block.bell", 0.55f);
        else if (g.score() > score) sound(p, "block.amethyst_block.chime", 1.3f);
        else sound(p, "block.bubble_column.bubble_pop", 1.1f);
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
                plugin.getSLF4JLogger().warn("Tide camera tracking timed out for {}", p.getName());
                leave(p, true);
                msg.send(p, "tide.full");
            }
            case ATTACH -> {
                // The server can retain a target that the client has already discarded.
                v.attaching = true;
                try {
                    if (p.getSpectatorTarget() != null) p.setSpectatorTarget(null);
                    p.setSpectatorTarget(camera);
                } finally {
                    v.attaching = false;
                }
                v.keys.reset(mask(p.getCurrentInput()));
                if (v.delay == 0) {
                    v.game.settle();
                    v.highlight = 0;
                    render(v);
                }
            }
        }
        return false;
    }

    void tick() {
        now++;
        for (var id : List.copyOf(views.keySet())) {
            Player p = Bukkit.getPlayer(id);
            View v = views.get(id);
            if (p == null || v == null) continue;
            if (v.camera == null || !v.camera.isValid()) {
                leave(p, true);
                continue;
            }
            if (now == v.settleAt && v.game.settle()) {
                v.highlight = 0;
                render(v);
            }
            if (!attach(p, v)) continue;
            if (v.delay > 0) {
                if (--v.delay == 0) {
                    if (v.game.over()) show(p, v);
                    else keyboard(p, v);
                }
                continue;
            }
            if (v.menu) {
                if (now == v.confirmUntil) show(p, v);
            } else if (now >= v.nextMove) {
                String direction = v.keys.poll();
                if (direction != null) input(p, direction);
            }
        }
    }

    private void leave(Player p, boolean teleport) {
        UUID id = p.getUniqueId();
        View v = views.remove(id);
        if (v == null) return;
        tables.puzzleSeat(id, false);
        try {
            seating.exit(p, v, teleport);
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
        if (v != null && !v.attaching) e.setCancelled(true);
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
