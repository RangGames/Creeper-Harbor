package wiki.creeper.harbor.mahjong;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;
import static wiki.creeper.harbor.mahjong.BoutiqueControls.*;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.Harbor;

final class Bakery implements Listener {
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<Integer, BakeryGame> games = new LinkedHashMap<>();
    private final Plugin plugin;

    private final FlagService flags;
    private final NamespacedKey scaleKey, wideKey, tutorialKey;
    private final Board board;
    private final Tables tables;
    private final Seating seating;
    private final Map<UUID, Camera> cameras = new HashMap<>();
    private int serial, ticks, generation;

    Bakery(Plugin plugin, Board board, Tables tables, Seating seating, FlagService flags) {
        this.flags = flags;
        scaleKey = new NamespacedKey(plugin, "boutique_scale");
        tutorialKey = new NamespacedKey(plugin, "boutique_tutorial");
        wideKey = new NamespacedKey(plugin, "boutique_wide");
        this.plugin = plugin;
        this.board = board;
        this.tables = tables;
        this.seating = seating;
    }

    private static final class Camera extends CameraSeat {
        final TideCamera link = new TideCamera();
        final BoutiqueFrame frame = new BoutiqueFrame();
        byte @Nullable [] shown;
        boolean ready, attaching;

        Camera(int slot) {
            super(slot, Key.key("harbor", "boutique"));
        }
    }

    LiteralCommandNode<CommandSourceStack> register(Commands commands) {
        var root =
                Commands.literal("부띠끄")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.bakery"))
                        .executes(
                                c -> {
                                    if (c.getSource().getExecutor() instanceof Player p) open(p);
                                    return 1;
                                })
                        .then(
                                Commands.literal("나가기")
                                        .executes(
                                                c -> {
                                                    if (c.getSource().getExecutor()
                                                            instanceof Player p) leave(p);
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("이름")
                                        .then(
                                                Commands.argument(
                                                                "name",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                c -> {
                                                                    if (c.getSource().getExecutor()
                                                                            instanceof Player p) {
                                                                        View v =
                                                                                views.get(
                                                                                        p
                                                                                                .getUniqueId());
                                                                        String name =
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                c,
                                                                                                "name")
                                                                                        .strip();
                                                                        if (v != null
                                                                                && name.matches(
                                                                                        "[가-힣a-zA-Z0-9 _-]{1,14}")) {
                                                                            BakeryGame g =
                                                                                    games.get(
                                                                                            v.room);
                                                                            if (g != null
                                                                                    && g.phase
                                                                                            == Phase
                                                                                                    .WAIT) {
                                                                                shop(g, v).name =
                                                                                        name;
                                                                                p.sendMessage(
                                                                                        Component
                                                                                                .text(
                                                                                                        "가게 이름을 "
                                                                                                                + name
                                                                                                                + "으로 변경했습니다.",
                                                                                                        AQUA));
                                                                                return 1;
                                                                            }
                                                                        }
                                                                        p.sendMessage(
                                                                                Component.text(
                                                                                        "모집 중인 방에서 한글·영문·숫자 등 1~14자로 지정하세요.",
                                                                                        YELLOW));
                                                                    }
                                                                    return 1;
                                                                })));
        var cmd = root.build();
        commands.register(cmd, "크리퍼 부띠끄", List.of("bakery", "빵집", "부티크"));
        return cmd;
    }

    boolean playing(Player p) {
        return cameras.containsKey(p.getUniqueId());
    }

    private void open(Player p) {
        UUID id = p.getUniqueId();
        if (playing(p)) {
            show(p, Objects.requireNonNull(views.get(id)));
            return;
        }
        if (tables.seated(id) || seating.pending(p)) {
            p.sendMessage(Component.text("기존 미니게임을 먼저 끝내 주세요.", YELLOW));
            return;
        }
        int slot = cameras.size() >= 16 ? -1 : board.claim();
        if (slot < 0) {
            p.sendMessage(Component.text("지금은 매장에 들어갈 수 없습니다.", RED));
            return;
        }
        View v = views.computeIfAbsent(id, View::new);
        var settings = p.getPersistentDataContainer();
        v.scale = settings.getOrDefault(scaleKey, PersistentDataType.INTEGER, 0);
        v.tutorial = settings.getOrDefault(tutorialKey, PersistentDataType.BOOLEAN, true);
        v.wide = settings.has(wideKey, PersistentDataType.BYTE);
        Camera cam = new Camera(slot);
        cameras.put(id, cam);
        tables.puzzleSeat(id, true);
        try {
            seating.enter(p, cam);
            if (cam.camera == null) {
                detach(p, true);
                return;
            }
            show(p, v);
            Harbor.api().guide(p, GuideTopic.BOUTIQUE);
        } catch (RuntimeException ex) {
            detach(p, true);
            throw ex;
        }
    }

    private void detach(Player p, boolean teleport) {
        UUID id = p.getUniqueId();
        Camera cam = cameras.remove(id);
        if (cam == null) return;
        tables.puzzleSeat(id, false);
        try {
            seating.exit(p, cam, teleport);
        } finally {
            board.release(cam.slot);
        }
    }

    private void render(View v, Camera cam) {
        int scale = v.scale;
        if (scale == 0) {
            scale =
                    BoutiqueMouse.sharedScale(
                            flags.playerValue(v.owner, "fx/settings/gui_scale").orElse("0"));
        }
        cam.frame.tutorial = v.tutorial;
        cam.frame.tool = v.erase ? 10 : CATALOG.indexOf(v.brush) + 1;
        byte[] data =
                cam.frame.encode(
                        games.get(v.room),
                        v.owner,
                        BoutiqueMouse.frameScale(scale, v.wide),
                        v.menu);
        if (!Arrays.equals(cam.shown, data)) {
            board.write(cam.slot, cam.shown, data);
            cam.shown = data;
        }
    }

    private void leave(Player p) {
        View v = views.remove(p.getUniqueId());
        if (v == null) return;
        detach(p, true);
        BakeryGame g = games.get(v.room);
        if (g != null) {
            if (g.phase != Phase.END) g.shops.remove(v.owner);
            release(v.room, g);
        }
        p.sendMessage(Component.text("크리퍼 부띠끄에서 나왔습니다.", GRAY));
    }

    private void release(int room, BakeryGame g) {
        if (g.shops.keySet().stream()
                .noneMatch(
                        id -> {
                            View member = views.get(id);
                            return member != null && member.room == room;
                        })) games.remove(room);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        detach(p, true);
        View v = views.get(p.getUniqueId());
        if (v != null) {
            BakeryGame g = games.get(v.room);
            if (g == null || g.phase == Phase.WAIT || g.phase == Phase.END) leave(p);
        }
    }

    private void choose(Player p, View v, int k, boolean right) {
        if (k != 56 && k != 57 && k != 90) v.page = 0;
        if (k == 56 || k == 57) {
            v.page = Math.max(0, v.page + (k == 56 ? -1 : 1));
            show(p, v);
            return;
        }
        if (k >= 60 && k <= 62) {
            v.office = k - 60;
            show(p, v);
            return;
        }
        if (k == 54 || k == 89 || k == 58) {
            v.tab = k == 54 ? Tab.ROOMS : k == 58 ? Tab.HELP : Tab.SETTINGS;
            show(p, v);
            return;
        }
        if (k == 55) {
            boolean cancel = v.tab == Tab.EXIT;
            BakeryGame game = games.get(v.room);
            v.tab = Tab.SHOP;
            if (game != null && active(game, v)) floorMode(p, v);
            else if (game != null && (game.phase == Phase.END || shop(game, v).out)) {
                v.tab = cancel ? Tab.RANK : Tab.EXIT;
                show(p, v);
            } else show(p, v);
            return;
        }
        if (k == 96) {
            v.tutorial = !v.tutorial;
            p.getPersistentDataContainer().set(tutorialKey, PersistentDataType.BOOLEAN, v.tutorial);
            show(p, v);
            return;
        }
        if (k == 95) {
            v.wide = !v.wide;
            if (v.wide)
                p.getPersistentDataContainer().set(wideKey, PersistentDataType.BYTE, (byte) 1);
            else p.getPersistentDataContainer().remove(wideKey);
            show(p, v);
            return;
        }
        if ((k >= 80 && k <= 88) || k == 94) {
            v.scale = k == 94 ? 9 : k - 80;
            if (v.scale == 0) p.getPersistentDataContainer().remove(scaleKey);
            else p.getPersistentDataContainer().set(scaleKey, PersistentDataType.INTEGER, v.scale);
            show(p, v);
            return;
        }
        if (k != 35) v.confirmWaste = false;
        if (k == 53 && v.tab == Tab.EXIT) {
            p.closeDialog();
            leave(p);
            return;
        }
        if (k == 53) {
            v.tab = Tab.EXIT;
            show(p, v);
            return;
        }
        if (v.tab == Tab.EXIT) {
            v.tab = Tab.SHOP;
            show(p, v);
            return;
        }
        if (k == 90) {
            show(p, v);
            return;
        }
        if (k == 91) {
            p.closeDialog();
            detach(p, true);
            if (v.room == 0) views.remove(v.owner);
            return;
        }
        if (k == 92) {
            floorMode(p, v);
            return;
        }
        BakeryGame g = games.get(v.room);
        if (g != null && g.phase != v.drawn) {
            show(p, v);
            return;
        }
        if (g == null) {
            if (k == 22) {
                g = new BakeryGame(ThreadLocalRandom.current());
                games.put(++serial, g);
                v.room = serial;
                g.add(v.owner, p.getName());
            } else {
                int id = v.invites.getOrDefault(k, 0);
                g = games.get(id);
                if (g != null && g.add(v.owner, p.getName())) v.room = id;
                else g = null;
            }
            if (g != null) v.tab = Tab.SHOP;
        } else if (v.drawn == g.phase) {
            if (!v.menu && (k == 45 || k == 9 + DOOR)) {
                show(p, v);
                return;
            }
            Shop current = shop(g, v);
            if (!v.menu && k >= 9 && k < 45 && (!g.canEdit() || current.ready)) {
                if (current.racks.containsKey(k - 9)) {
                    v.rack = k - 9;
                    v.slot = 0;
                    v.tab = Tab.RACK;
                    show(p, v);
                }
                return;
            }
            act(v, g, k, right);
        }

        if (g != null
                && active(g, v)
                && v.tab == Tab.SHOP
                && (k == 45 || k == 52 || !v.menu || (k >= 9 && k < 45))) {
            floorMode(p, v);
            return;
        }
        show(p, v);
    }

    void tick() {
        ticks++;
        if (ticks % 2 == 0)
            for (var entry : games.entrySet()) {
                BakeryGame game = entry.getValue();
                Phase prev = game.phase;
                game.step();
                if (prev != game.phase) {
                    for (var member : game.shops.entrySet()) {
                        Player p = Bukkit.getPlayer(member.getKey());
                        if (p == null) continue;
                        Shop s = member.getValue();
                        String summary = s.news;
                        if (game.phase == Phase.END && !s.out)
                            summary = (game.ranking().indexOf(s) + 1) + "위 · " + won(s.money);
                        if (playing(p)) continue;
                        p.sendMessage(
                                Component.text(
                                        "[크리퍼 부띠끄 #"
                                                + entry.getKey()
                                                + "] "
                                                + game.phase.title
                                                + " · "
                                                + summary
                                                + "   /미니게임 크리퍼부띠끄",
                                        AQUA));
                    }
                }
            }

        for (var entry : List.copyOf(cameras.entrySet())) {
            UUID id = entry.getKey();
            Player p = Bukkit.getPlayer(id);
            Camera cam = entry.getValue();
            View v = views.get(id);
            if (p == null || v == null) continue;
            if (cam.camera == null || !cam.camera.isValid()) {
                detach(p, true);
                continue;
            }
            boolean was = cam.ready;
            if (!attach(p, cam)) continue;
            BakeryGame g = games.get(v.room);
            if (!was) {
                v.actions.clear();
                if (g != null && active(g, v) && v.tab == Tab.SHOP) floorMode(p, v);
                else show(p, v);
            } else if (g != null && g.phase != v.drawn) {
                draw(v, games);
                if (active(g, v)
                        && v.tab == Tab.SHOP
                        && (g.phase == Phase.FIT
                                || g.phase == Phase.PREP
                                || g.phase == Phase.OPEN
                                || g.phase == Phase.COUNT)) floorMode(p, v);
                else show(p, v);
            }
            if (g != null
                    && v.menu
                    && ((v.tab == Tab.SHOP && (g.phase == Phase.SITE || g.phase == Phase.WAIT))
                            || v.tab == Tab.PLOTS)
                    && cam.frame.members != members(g)) show(p, v);
            if (ticks % 2 == 0) render(v, cam);
        }
        if (ticks % 20 == 0)
            for (View v : List.copyOf(views.values())) {
                BakeryGame g = games.get(v.room);
                if (Bukkit.getPlayer(v.owner) == null && (g == null || g.phase == Phase.END)) {
                    views.remove(v.owner);
                    if (g != null) release(v.room, g);
                }
            }
    }

    private boolean attach(Player p, Camera v) {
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
                        .warn("Boutique camera tracking timed out for {}", p.getName());
                detach(p, true);
                p.sendMessage(Component.text("카메라 연결 지연 · /미니게임 크리퍼부띠끄 로 다시 열어 주세요", YELLOW));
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
            }
        }
        return false;
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        for (UUID id : cameras.keySet()) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null) seating.hideFrom(e.getPlayer(), viewer);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void stop(PlayerStopSpectatingEntityEvent e) {
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v != null && !v.attaching) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void teleport(PlayerTeleportEvent e) {
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) e.setCancelled(true);
        else if (!Board.WORLD.equals(e.getTo().getWorld().getName())) detach(e.getPlayer(), false);
    }

    // A player controlling the camera sends key changes, not free-flight movement.
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void drift(PlayerMoveEvent e) {
        if (e instanceof PlayerTeleportEvent) return;
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching || !v.ready) return;
        var camera = v.camera;
        if (camera == null || !camera.getWorld().equals(e.getTo().getWorld())) return;
        if (camera.getLocation().distanceSquared(e.getTo()) > 0.25 || e.getTo().getPitch() > -89f) {
            v.link.refresh();
            v.ready = false;
        }
    }

    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) detach(p, true);
        views.clear();
        games.clear();
    }

    private void floorMode(Player p, View v) {
        BakeryGame g = games.get(v.room);
        Camera cam = cameras.get(v.owner);
        if (cam == null) return;
        if (g == null || !active(g, v)) {
            show(p, v);
            return;
        }
        v.tab = Tab.SHOP;
        if (!v.menu
                && v.actions.contains(
                        switch (g.phase) {
                            case FIT -> 63;
                            case COUNT, OPEN -> 50;
                            default -> 52;
                        })) {
            render(v, cam);
            return;
        }
        v.menu = false;
        v.token = ++generation;
        v.actions.clear();
        v.confirmWaste = false;
        draw(v, games);
        render(v, cam);
        p.showDialog(BoutiqueMouse.dialog(v.wide, g.phase, k -> key(v, k)));
    }

    private static Key key(View v, int id) {
        v.actions.add(id);
        return Key.key("boutique", v.token + "/" + id);
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals("boutique")
                || !(event.getCommonConnection() instanceof PlayerGameConnection connection))
            return;
        Player p = connection.getPlayer();
        String[] parts = id.value().split("/", -1);
        if (parts.length != 2) return;
        final int token, code;
        try {
            token = Integer.parseInt(parts[0]);
            code = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return;
        }
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            View v = views.get(p.getUniqueId());
                            if (!p.isOnline()
                                    || v == null
                                    || !playing(p)
                                    || v.token != token
                                    || !v.actions.contains(code)) return;
                            choose(p, v, code % 100, code >= 100);
                        });
    }

    private void show(Player p, View v) {
        Camera cam = cameras.get(v.owner);
        if (cam == null) return;
        v.menu = true;
        v.token = ++generation;
        v.actions.clear();
        draw(v, games);
        var panel = BoutiqueMenus.build(v, games);
        cam.frame.panel = panel;
        BakeryGame game = games.get(v.room);
        if (game != null) cam.frame.members = members(game);
        render(v, cam);
        if (cam.ready) p.showDialog(panel.dialog(k -> key(v, k)));
    }
}
