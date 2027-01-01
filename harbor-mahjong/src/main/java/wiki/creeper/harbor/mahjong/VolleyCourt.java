package wiki.creeper.harbor.mahjong;

import static wiki.creeper.harbor.mahjong.VolleyRules.*;

import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.*;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.FurnitureSitEvent;

final class VolleyCourt implements Listener {
    private static final Particle.DustOptions IN =
            new Particle.DustOptions(Color.fromRGB(0x24F5FC), 1.05f);
    private static final Particle.DustOptions OUT =
            new Particle.DustOptions(Color.fromRGB(0xFF553C), 1.05f);
    private static final Particle.DustOptions CENTER = new Particle.DustOptions(Color.WHITE, 1.25f);
    private @Nullable Landing landing;
    private int landingTick;
    private final HarborApi api;
    private final Predicate<Player> busy;
    private final VolleyBoard board;
    private final List<Player> roster = new ArrayList<>();
    private final Set<Player> ready = new HashSet<>();
    private final Set<UUID> insideCourt = new HashSet<>();
    private final Map<Player, ItemDisplay> viewers = new HashMap<>();
    private final Map<Player, Integer> lastJump = new HashMap<>();
    private final Map<Player, org.bukkit.util.Vector> jumps = new HashMap<>();
    private final Set<Player> waitingScreens = new HashSet<>();
    private boolean refreshPending;
    private final Map<Player, Integer> hits = new HashMap<>();
    private final List<Place> seats = new ArrayList<>();
    private final BossBar bar =
            BossBar.bossBar(Component.empty(), 0, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
    private VolleyRules rules = new VolleyRules(1, 0, 3, 21);

    private enum Phase {
        OPEN,
        WAIT,
        BREAK,
        SERVE,
        LIVE
    }

    private Phase phase = Phase.OPEN;
    private int clock, deadline, epoch, nextInvite;
    private Ball ball = new Ball(0, 0, 0);
    private @Nullable ItemDisplay model;
    private @Nullable Interaction target;

    VolleyCourt(ModuleContext ctx, Predicate<Player> busy) {
        this.api = ctx.api();
        this.busy = busy;
        board = new VolleyBoard(ctx, p -> !playing(p) && available(p));
        ctx.listen(board);
        seats.add(new Place(-60, -23));
        seats.add(new Place(-37, -23));
        seats.addAll(perimeter());
    }

    LiteralCommandNode<CommandSourceStack> register(Commands commands) {
        var node =
                Commands.literal("비치발리볼")
                        .requires(s -> s.getExecutor() instanceof Player)
                        .executes(
                                c -> {
                                    if (c.getSource().getExecutor() instanceof Player p) menu(p);
                                    return 1;
                                })
                        .build();
        commands.register(node, "비치발리볼", List.of("배구"));
        var giveUp =
                Commands.literal("기권")
                        .requires(s -> s.getExecutor() instanceof Player)
                        .executes(
                                c -> {
                                    if (!(c.getSource().getExecutor() instanceof Player p))
                                        return 0;
                                    if (!player(p)) {
                                        p.sendMessage(msg("not_playing"));
                                        return 0;
                                    }
                                    leave(p);
                                    return 1;
                                })
                        .build();
        commands.register(giveUp, "비치발리볼 기권", List.of());
        return node;
    }

    private Component msg(String key, Object... values) {
        TagResolver[] tags = new TagResolver[values.length];
        for (int i = 0; i < values.length; i++)
            tags[i] = Placeholder.unparsed("v" + i, String.valueOf(values[i]));
        return api.messages().get("volley." + key, tags);
    }

    private Component team(int n) {
        return msg(n == 0 ? "blue" : "orange");
    }

    private void announce(Component message) {
        for (Player p : roster) p.sendMessage(message);
        for (Player p : viewers.keySet()) p.sendMessage(message);
    }

    boolean playing(Player p) {
        return roster.contains(p) || viewers.containsKey(p);
    }

    private boolean active() {
        return phase != Phase.OPEN && phase != Phase.WAIT;
    }

    private boolean available(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.getWorld().getName().equals("world")
                && p.getGameMode() != GameMode.SPECTATOR
                && !p.isInsideVehicle()
                && !api.players().frozen(p.getUniqueId())
                && !busy.test(p);
    }

    private void menu(Player p) {
        if (viewers.containsKey(p)) {
            unseat(p);
            return;
        }
        if (!available(p)) return;
        var menu = new DialogMenu(api, p);
        List<Component> body = new ArrayList<>();
        int token = epoch;
        if (roster.contains(p)) {
            int side = roster.indexOf(p) % 2;
            body.add(team(side));
            if (active()) {
                menu.add(
                        msg("timeout"),
                        () -> {
                            if (epoch != token || !roster.contains(p)) return;
                            if (phase != Phase.BREAK
                                    || rules.usedTimeout[side]
                                    || deadline - clock > 100) {
                                p.sendMessage(msg("unavailable"));
                                return;
                            }
                            rules.usedTimeout[side] = true;
                            announce(team(side).append(msg("pause")));
                            deadline += 600;
                        });
                menu.add(
                        msg("forfeit"),
                        () -> {
                            if (epoch == token && roster.contains(p)) leave(p);
                        });
            } else {
                menu.add(
                        msg(ready.contains(p) ? "unready" : "ready"),
                        () -> {
                            if (epoch != token || phase != Phase.WAIT || !roster.contains(p))
                                return;
                            if (!ready.add(p)) ready.remove(p);
                            status();
                            if (roster.size() == rules.size * 2
                                    && ready.size() == roster.size()
                                    && roster.stream().allMatch(this::available)) start();
                        });
                menu.add(
                        msg("cancel"),
                        () -> {
                            if (epoch == token && phase == Phase.WAIT) leave(p);
                        });
            }
        } else {
            if (phase == Phase.OPEN) {
                menu.add(
                        msg("start"),
                        () -> {
                            if (!available(p)) return;
                            if (epoch != token || phase != Phase.OPEN) {
                                menu(p);
                                return;
                            }
                            var modes = new DialogMenu(api, p);
                            for (int n : List.of(1, 2))
                                modes.add(msg("mode", n), () -> settings(p, n, token));
                            modes.show(msg("title"), List.of(msg("rules")), 2);
                        });
            } else if (phase == Phase.WAIT && roster.size() < 2 * rules.size) {
                menu.add(
                        msg("join", rules.size, roster.size(), rules.size * 2),
                        () -> join(p, rules.size, token, rules.rounds, rules.target));
            }
            menu.add(msg("watch"), () -> watch(p));
        }
        if (active()) body.add(bar.name());
        if (phase != Phase.OPEN) body.add(msg("format", rules.rounds, rules.target));
        if (phase == Phase.WAIT) {
            for (int i = 0; i < roster.size(); i++) {
                Player q = roster.get(i);
                body.add(
                        team(i % 2)
                                .append(
                                        msg(
                                                ready.contains(q) ? "prepared" : "waiting",
                                                q.getName())));
            }
        }
        body.add(msg("controls"));
        body.add(msg("help"));
        if (phase == Phase.WAIT && roster.contains(p)) {
            waitingScreens.add(p);
            menu.add(api.messages().get("dialog_menu.close"), () -> waitingScreens.remove(p));
        } else menu.closeButton(api.messages().get("dialog_menu.close"), 2);
        menu.show(msg("title"), body, 2);
    }

    private void settings(Player p, int n, int token) {
        if (!available(p) || playing(p)) return;
        if (token != epoch || phase != Phase.OPEN) {
            menu(p);
            return;
        }
        var options = new DialogMenu(api, p);
        for (int rounds : List.of(1, 2, 3)) {
            for (int target : List.of(11, 21)) {
                options.add(msg("format", rounds, target), () -> join(p, n, token, rounds, target));
            }
        }
        options.closeButton(api.messages().get("dialog_menu.close"), 2);
        options.show(msg("mode", n), List.of(msg("rules")), 2);
    }

    private void join(Player p, int n, int token, int rounds, int target) {
        if (playing(p) || !available(p)) return;
        if (token != epoch || active() || roster.size() >= 2 * n) {
            menu(p);
            return;
        }
        boolean first = phase == Phase.OPEN;
        if (first) {
            rules = new VolleyRules(n, coin(), rounds, target);
            phase = Phase.WAIT;
            epoch++;
            deadline = clock + 3600;
        }
        if (n != rules.size) return;
        roster.add(p);
        if (first && clock >= nextInvite) {
            nextInvite = clock + 600;
            for (Player other : p.getWorld().getPlayers()) {
                if (!playing(other))
                    other.sendMessage(
                            msg("invite", p.getName(), n, rounds, target)
                                    .clickEvent(
                                            wiki.creeper.harbor.core.api.CommandClicks.run(
                                                    "/비치발리볼")));
            }
        }
        waitingScreens.add(p);
        status();
    }

    private static int coin() {
        return ThreadLocalRandom.current().nextInt(2);
    }

    private void status() {
        // Coalesce simultaneous replies before replacing their single-use dialog tickets.
        refreshPending = true;
        announce(
                msg("count", roster.size(), rules.size * 2, ready.size())
                        .clickEvent(wiki.creeper.harbor.core.api.CommandClicks.run("/비치발리볼")));
    }

    private void watch(Player p) {
        if (playing(p) || !available(p)) return;
        World world = p.getWorld();
        for (Place place : seats) {
            boolean high = place.x() == -60 || place.x() == -37;
            double x = place.x() + .5, z = place.z() + .5;
            Location floor = new Location(world, x, FLOOR, z);
            if (high
                    && api.furniture()
                            .furnitureAt(floor)
                            .filter(f -> f.id().path().equals("furniture/referee_chair"))
                            .isEmpty()) continue;
            Location at = new Location(world, x, high ? 106.5 : FLOOR, z);
            at.setDirection(new Location(world, -48, 102, NET).subtract(at).toVector());
            // The top half of the referee seat sits inside its own barrier block.
            Location check = high ? at.clone().add(0, .5, 0) : at;
            if (!check.getBlock().isPassable()
                    || !check.clone().add(0, 1, 0).getBlock().isPassable()
                    || world.getNearbyPlayers(at, .7, 1.6, .7).stream()
                            .anyMatch(other -> !other.equals(p))) continue;
            if (!p.teleport(check)) return;
            ItemDisplay seat = world.spawn(at, ItemDisplay.class, e -> e.setPersistent(false));
            if (!seat.addPassenger(p)) {
                seat.remove();
                exit(p);
                return;
            }
            viewers.put(p, seat);
            if (active()) p.showBossBar(bar);
            p.sendMessage(msg("sitting"));
            return;
        }
        p.sendMessage(msg("full"));
    }

    @EventHandler
    public void sit(FurnitureSitEvent event) {
        Location loc = event.location();
        if (playing(event.player())
                || viewers.values().stream()
                        .anyMatch(
                                s ->
                                        s.getWorld().equals(loc.getWorld())
                                                && s.getLocation().getBlockX() == loc.getBlockX()
                                                && s.getLocation().getBlockZ() == loc.getBlockZ()))
            event.setCancelled(true);
    }

    private void unseat(Player p) {
        ItemDisplay seat = viewers.remove(p);
        if (seat == null) return;
        seat.remove();
        exit(p);
    }

    private void exit(Player p) {
        p.hideBossBar(bar);
        if (p.isOnline() && !p.isDead() && p.getWorld().getName().equals("world")) {
            p.setFallDistance(0);
            p.setVelocity(new org.bukkit.util.Vector());
            p.teleport(new Location(p.getWorld(), -48, 100, -5, 180, 0));
        }
    }

    private void leave(Player p) {
        if (viewers.containsKey(p)) {
            unseat(p);
            return;
        }
        int i = roster.indexOf(p);
        if (i < 0) return;
        if (active()) {
            board.record(rules, roster, i);
            announce(msg("left", p.getName()).append(team(1 - i % 2)).append(msg("forfeit_win")));
            shutdown();
        } else {
            roster.remove(p);
            waitingScreens.remove(p);
            ready.clear();
            epoch++;
            if (roster.isEmpty()) {
                phase = Phase.OPEN;
            } else {
                announce(msg("changed"));
                status();
            }
        }
    }

    void disable() {
        board.clearLabel();
        shutdown();
    }

    private void shutdown() {
        epoch++;
        phase = Phase.OPEN;
        clearBall();
        List<Player> players = List.copyOf(roster);
        roster.clear();
        ready.clear();
        hits.clear();
        waitingScreens.clear();
        lastJump.clear();
        jumps.clear();
        for (Player p : players) exit(p);
        for (Player p : List.copyOf(viewers.keySet())) unseat(p);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        insideCourt.remove(p.getUniqueId());
        leave(p);
    }

    private void start() {
        waitingScreens.clear();
        epoch++;
        phase = Phase.BREAK;
        deadline = clock + 100;
        updateScore();
        for (int i = 0; i < roster.size(); i++) {
            Player p = roster.get(i);
            var _ = api.dialogs().reserve(p);
            p.closeDialog();
            p.showBossBar(bar);
            p.sendMessage(team(i % 2).append(msg("controls")));
        }
        for (Player p : viewers.keySet()) p.showBossBar(bar);
        position();
    }

    private void position() {
        for (int i = 0; i < roster.size(); i++) {
            Player p = roster.get(i);
            int sign = rules.side(i % 2);
            double x = rules.size == 1 ? -48 : i < 2 ? -52 : -44;
            double z = rules.startZ(i);
            if (p.isFlying()) p.setFlying(false);
            p.setVelocity(new org.bukkit.util.Vector());
            if (!p.teleport(new Location(p.getWorld(), x, FLOOR, z, sign > 0 ? 180 : 0, 0))) {
                announce(msg("interrupted"));
                shutdown();
                return;
            }
        }
    }

    private boolean ensurePositions() {
        for (int slot = 0; slot < roster.size(); slot++) {
            var at = roster.get(slot).getEyeLocation();
            if (!rules.positioned(slot, at.getX(), at.getZ())) {
                // Repair a stale move or teleport before starting the service clock.
                clearBall();
                phase = Phase.BREAK;
                deadline = clock + 40;
                position();
                return false;
            }
        }
        return true;
    }

    private void updateScore() {
        bar.name(
                msg(
                        "score",
                        rules.set(),
                        rules.sets[0],
                        rules.points[0],
                        rules.points[1],
                        rules.sets[1],
                        roster.get(rules.server()).getName(),
                        rules.rounds,
                        rules.target));
        bar.progress(
                Math.min(1f, (float) Math.max(rules.points[0], rules.points[1]) / rules.goal()));
    }

    void tick() {
        clock++;
        if (refreshPending) {
            refreshPending = false;
            if (phase == Phase.WAIT) for (Player p : List.copyOf(waitingScreens)) menu(p);
        }
        if (!jumps.isEmpty()) {
            jumps.forEach(
                    (p, v) -> {
                        if (player(p) && available(p)) {
                            p.setFallDistance(0);
                            p.setVelocity(v);
                        }
                    });
            jumps.clear();
        }
        for (Player p : List.copyOf(viewers.keySet())) {
            if (!p.isOnline()
                    || !Objects.equals(p.getVehicle(), viewers.get(p))
                    || p.getCurrentInput().isSneak()) unseat(p);
        }
        if (clock % 5 == 0) {
            World world = Bukkit.getWorld("world");
            if (world == null) return;
            Set<UUID> present = new HashSet<>();
            for (Player p : world.getPlayers()) {
                Location l = Objects.requireNonNull(p.getLocation());
                if (l.getY() < 99 || l.getY() > 105 || !inside(l.getX(), l.getZ())) continue;
                if (!playing(p) && !available(p)) continue;
                present.add(p.getUniqueId());
                if (!playing(p) && !insideCourt.contains(p.getUniqueId())) menu(p);
            }
            insideCourt.clear();
            insideCourt.addAll(present);
            for (Player p : List.copyOf(roster)) {
                if (!available(p)) {
                    leave(p);
                    return;
                }
                if (active()) {
                    Location l = Objects.requireNonNull(p.getLocation());
                    if (l.getX() < -61
                            || l.getX() > -35
                            || l.getZ() < -40
                            || l.getZ() > -5
                            || l.getY() < 98
                            || l.getY() > 110) {
                        leave(p);
                        return;
                    }
                }
            }
        }
        if (phase == Phase.OPEN) return;
        int left = deadline - clock;
        if (phase == Phase.WAIT) {
            if (left <= 0) {
                announce(msg("expired"));
                for (Player p : waitingScreens) p.closeDialog();
                waitingScreens.clear();
                roster.clear();
                ready.clear();
                phase = Phase.OPEN;
                epoch++;
            } else if (clock % 20 == 0)
                for (Player p : roster)
                    p.sendActionBar(msg("queue", ready.size(), 2 * rules.size, (left + 19) / 20));
            return;
        }
        Player server = roster.get(rules.server());
        if (phase == Phase.BREAK) {
            if (left > 0) {
                if (left % 20 == 0)
                    for (Player p : roster)
                        p.sendActionBar(msg("next", server.getName(), left / 20));
                return;
            }
            if (!ensurePositions()) return;
            phase = Phase.SERVE;
            deadline = clock + 100;
            ItemStack item = ItemStack.of(Material.PAPER);
            if (!ItemModels.apply(item, "harbor:decor/volleyball")) {
                announce(msg("interrupted"));
                shutdown();
                return;
            }
            attach(server);
            model =
                    server.getWorld()
                            .spawn(
                                    displayAt(server.getWorld()),
                                    ItemDisplay.class,
                                    e -> {
                                        e.setItemDisplayTransform(
                                                ItemDisplay.ItemDisplayTransform.NONE);
                                        e.setItemStack(item);
                                        e.setPersistent(false);
                                        e.setTeleportDuration(1);
                                    });
            // Displays provide no target for an empty-hand use packet.
            target =
                    server.getWorld()
                            .spawn(
                                    new Location(
                                            server.getWorld(), ball.x, ball.y - RADIUS, ball.z),
                                    Interaction.class,
                                    e -> {
                                        e.setInteractionWidth((float) (2 * RADIUS));
                                        e.setInteractionHeight((float) (2 * RADIUS));
                                        e.setPersistent(false);
                                    });
            server.getWorld().playSound(server.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1, 1.5f);
        }
        if (phase == Phase.SERVE) {
            if (!ensurePositions()) return;
            if (clock >= deadline) {
                point(1 - rules.serving, Fault.LATE);
                return;
            }
            attach(server);
            if (clock % 4 == 0) server.sendActionBar(msg("serve", (deadline - clock + 19) / 20));
        } else {
            Fault fault = ball.step(rules);
            if (fault != Fault.NONE) {
                int loser = fault == Fault.GROUND ? rules.team(ball.z) : rules.last % 2;
                point(1 - loser, fault);
                return;
            }
            if ((landingTick - clock) % 3 == 0) markLanding();
            if (ball.smash)
                server.getWorld()
                        .spawnParticle(Particle.FLAME, ball.x, ball.y, ball.z, 3, .07, .07, .07, 0);
            if (clock % 3 == 0) {
                Component hint = msg(ball.vy > 0 ? "rising" : "falling", rules.contacts);
                for (Player p : roster) p.sendActionBar(hint);
            }
        }
        ItemDisplay display = model;
        if (display == null || !display.isValid()) {
            announce(msg("interrupted"));
            shutdown();
            return;
        }
        display.teleport(displayAt(server.getWorld()));
        if (target != null)
            target.teleport(new Location(server.getWorld(), ball.x, ball.y - RADIUS, ball.z));
    }

    private void attach(Player p) {
        Location l = p.getEyeLocation();
        ball = new Ball(l.getX(), l.getY() + .35, l.getZ() - rules.side(rules.serving) * .75);
    }

    private Location displayAt(World w) {
        return new Location(w, ball.x, ball.y + 3.5 / 16, ball.z);
    }

    private void markLanding() {
        Landing target = landing;
        if (target == null) return;
        // Keep the center fixed and tighten the ring as the ball approaches the floor.
        double radius = .42 + .5 * Math.clamp((landingTick - clock) / 24.0, 0, 1);
        Particle.DustOptions color = target.inBounds() ? IN : OUT;
        for (int i = 0; i < 12; i++) {
            double angle = i * Math.PI / 6;
            double x = target.x() + radius * Math.cos(angle);
            double z = target.z() + radius * Math.sin(angle);
            for (Player p : roster)
                p.spawnParticle(Particle.DUST, x, FLOOR + .08, z, 1, 0, 0, 0, 0, color);
        }
        for (Player p : roster)
            p.spawnParticle(
                    Particle.DUST, target.x(), FLOOR + .1, target.z(), 1, 0, 0, 0, 0, CENTER);
    }

    private void clearBall() {
        landing = null;
        if (model != null) model.remove();
        model = null;
        if (target != null) target.remove();
        target = null;
    }

    private void point(int winner, Fault fault) {
        clearBall();
        Point result = rules.score(winner, coin());
        announce(
                team(winner)
                        .append(msg("point", result.blue(), result.orange()))
                        .append(msg("fault." + fault.name().toLowerCase(Locale.ROOT))));
        if (result.finished()) {
            board.record(rules, roster, -1);
            int overall = rules.matchWinner();
            announce(
                    overall < 0
                            ? msg("draw")
                            : team(overall).append(msg("win", rules.sets[0], rules.sets[1])));
            shutdown();
            return;
        }
        if (result.setDone())
            announce(team(winner).append(msg("set", rules.sets[0], rules.sets[1])));
        if (result.swapped()) announce(msg("swap"));
        if (result.technical()) announce(msg("technical"));
        phase = Phase.BREAK;
        deadline = clock + (result.setDone() ? 1200 : result.technical() ? 600 : 80);
        jumps.clear();
        lastJump.clear();
        hits.clear();
        updateScore();
        position();
    }

    private boolean player(Player p) {
        return active() && roster.contains(p);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void swing(PlayerArmSwingEvent event) {
        if (event.getHand() == EquipmentSlot.HAND && player(event.getPlayer()))
            hit(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void click(PlayerInteractEvent event) {
        if (!player(event.getPlayer())) return;
        event.setCancelled(true);
        if (event.getAction().isRightClick()) hit(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEntityEvent event) {
        if (!player(event.getPlayer())) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) hit(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void damage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && player(p)) {
            event.setCancelled(true);
            hit(p, false);
        } else if (event.getEntity() instanceof Player victim && playing(victim))
            event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (!player(p) || !event.hasChangedPosition()) return;
        Location to = event.getTo();
        int side = rules.side(roster.indexOf(p) % 2);
        if ((to.getZ() - NET) * side < .32
                || to.getX() < -59
                || to.getX() > -37
                || to.getZ() < -38
                || to.getZ() > -7) {
            event.setCancelled(true);
            return;
        }
        // Never score or teleport inside a cancelled move: Paper restores the old position
        // after the handler returns, potentially undoing a side change for just this player.
        if ((phase == Phase.BREAK || phase == Phase.SERVE)
                && roster.get(rules.server()).equals(p)
                && !serveZone(to.getX(), to.getZ(), side)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void jump(com.destroystokyo.paper.event.player.PlayerJumpEvent event) {
        Player p = event.getPlayer();
        if (!player(p) || !p.isSneaking() || !p.getCurrentInput().isJump()) return;
        // Suppress the LobbySuperJump listener and restore takeoff after Paper rolls back movement.
        event.setCancelled(true);
        if (clock - lastJump.getOrDefault(p, -8) < 8) return;
        lastJump.put(p, clock);
        var velocity = p.getVelocity().setY(.42);
        jumps.put(p, velocity.add(event.getTo().getDirection().multiply(.9)));
    }

    @EventHandler
    public void fly(PlayerToggleFlightEvent event) {
        if (player(event.getPlayer()) && event.isFlying()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void interactAt(PlayerInteractAtEntityEvent event) {
        interact(event);
    }

    private void hit(Player p, boolean right) {
        if ((phase != Phase.SERVE && phase != Phase.LIVE) || clock - hits.getOrDefault(p, -10) < 4)
            return;
        int slot = roster.indexOf(p), side = slot % 2;
        Location l = p.getEyeLocation();
        Stroke stroke;
        if (phase == Phase.SERVE) {
            if (right || slot != rules.server()) return;
            if (!ensurePositions()) return;
            attach(p);
            stroke = Stroke.SERVE;
        } else {
            if (rules.served && rules.serving == side) return;
            if ((ball.z - NET) * rules.side(side) < 0
                    || l.distanceSquared(new Location(p.getWorld(), ball.x, ball.y, ball.z))
                            > 12.25) return;
            boolean block =
                    right
                            && l.getY() > 101.9
                            && Math.abs(l.getZ() - NET) < 2
                            && ball.y > NET_TOP
                            && rules.last % 2 != side;
            stroke = stroke(right, p.isSneaking(), block);
        }
        hits.put(p, clock);
        Fault fault = rules.touch(slot, stroke, ball.y);
        if (fault != Fault.NONE) {
            point(1 - side, fault);
            return;
        }
        phase = Phase.LIVE;
        ball.hit(stroke, l.getYaw(), l.getPitch());
        landing = ball.predict(rules).orElse(null);
        if (landing != null) {
            landingTick = clock + landing.ticks();
            markLanding();
        }
        p.getWorld()
                .playSound(
                        p.getLocation(),
                        Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK,
                        1,
                        stroke == Stroke.SMASH ? .6f : 1.3f);
        if (stroke == Stroke.SMASH)
            p.getWorld().spawnParticle(Particle.CRIT, ball.x, ball.y, ball.z, 24, .2, .2, .2, .3);
    }
}
