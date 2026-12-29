package wiki.creeper.harbor.world.housing;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.WorldBorderService;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.api.event.PlotLoadedEvent;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Who is standing in which plot (proposed). Entering a plot shows its name and greeting, applies
 * the plot's personal time and weather and counts the visit (once a day per visitor). Players who
 * may not enter (banned, or the visit policy excludes them) are stopped at the edge; one who is
 * already inside, for example after a ban, returns to the previous port. Main thread only.
 */
final class PlotPresence implements Listener {

    private final WorldKit kit;
    private final PlotStore store;
    private final Map<UUID, Long> inside = new HashMap<>();

    /** Last plot whose title a player saw, and when (no title spam along a plot edge). */
    private final Map<UUID, long[]> lastTitle = new HashMap<>();

    private static final long TITLE_COOLDOWN_MS = 30_000;

    private final HousingReturn returns;

    PlotPresence(WorldKit kit, PlotStore store, HousingReturn returns) {
        this.returns = returns;
        this.kit = kit;
        this.store = store;
    }

    // ------------------------------------------------------------------ rules

    /** Whether the player may be inside the plot (bans first, then the visit policy). */
    static boolean allowed(Player player, PlotState state) {
        if (state.info.theme().equals("default")
                && !state.info.owner().equals(player.getUniqueId())) return false;
        if (player.hasPermission("harbor.world.bypass")) {
            return true;
        }
        UUID uuid = player.getUniqueId();
        if (state.profile.banned().contains(uuid) && !state.info.owner().equals(uuid)) {
            return false;
        }
        return PlotAccess.can(player, state.info, PlotPermission.VISIT);
    }

    void eject(Player player, PlotState state, String reason) {
        inside.remove(player.getUniqueId());
        clearAmbience(player);
        returns.leave(player);
        kit.send(player, reason, Placeholder.unparsed("name", displayName(state)));
    }

    String displayName(PlotState state) {
        String name = state.profile.name();
        if (!name.isEmpty()) {
            return name;
        }
        return plain(
                kit.api()
                        .messages()
                        .get(
                                "world.housing.default_name",
                                Placeholder.unparsed("owner", state.info.ownerName())));
    }

    private static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(c);
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        World world = to.getWorld();
        if (world == null || !store.isHousingWorld(world)) {
            return;
        }
        Player player = event.getPlayer();
        Optional<PlotState> target = store.stateAt(to);
        Long current = inside.get(player.getUniqueId());
        if (!PlotGrid.cellAt(from.getX(), from.getZ(), kit.balance().housingCell())
                .equals(PlotGrid.cellAt(to.getX(), to.getZ(), kit.balance().housingCell()))) {
            event.setCancelled(true);
            return;
        }
        if (target.isPresent() && !allowed(player, target.get())) {
            PlotInfo plot = target.get().info;
            if (plot.contains(plot.world(), from.getX(), from.getZ())) {
                // Already inside (the plot finished loading after they walked in): return home
                recheck(player);
                return;
            }
            if (current == null || current != plot.plotId()) {
                // Stop at the edge instead of walking in
                event.setCancelled(true);
                kit.actionBar(
                        player,
                        "world.housing.entry_denied",
                        Placeholder.unparsed("name", displayName(target.get())));
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAcceptedMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;
        World world = to.getWorld();
        if (world != null && store.isHousingWorld(world)) {
            update(event.getPlayer(), store.stateAt(to).orElse(null));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        var _ = kit.tasks().later(2, () -> recheck(player));
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (inside.remove(player.getUniqueId()) != null) clearAmbience(player);
        var _ = kit.tasks().later(2, () -> recheck(player));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Plots load asynchronously; check again once they are in
        var _ = kit.tasks().later(10, () -> recheck(player));
        var _ = kit.tasks().later(40, () -> recheck(player));
    }

    @EventHandler
    public void onPlotLoaded(PlotLoadedEvent event) {
        // A visitor can still be stationary when an asynchronous load finishes.
        PlotInfo plot = event.plot();
        World world = kit.bukkitWorld(plot.world());
        if (world == null) return;
        for (Player player : world.getPlayers()) {
            Location at = WorldKit.loc(player);
            if (plot.contains(plot.world(), at.getX(), at.getZ())) recheck(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        inside.remove(event.getPlayer().getUniqueId());
        lastTitle.remove(event.getPlayer().getUniqueId());
    }

    /** Re-evaluates the player's plot (after teleports, joins and setting changes). */
    void recheck(Player player) {
        if (!player.isOnline()) {
            return;
        }
        World world = player.getWorld();
        if (!store.isHousingWorld(world)) {
            if (inside.remove(player.getUniqueId()) != null) {
                clearAmbience(player);
            }
            return;
        }
        Optional<PlotState> target = store.stateAt(WorldKit.loc(player));
        if (target.isPresent() && !allowed(player, target.get())) {
            boolean banned = target.get().profile.banned().contains(player.getUniqueId());
            eject(
                    player,
                    target.get(),
                    banned ? "world.housing.ejected_banned" : "world.housing.ejected_closed");
            return;
        }
        update(player, target.orElse(null));
    }

    /** After a plot's settings changed: re-applies ambience and removes players now excluded. */
    void refresh(PlotState state) {
        long id = state.info.plotId();
        for (Map.Entry<UUID, Long> e : Map.copyOf(inside).entrySet()) {
            if (e.getValue() != id) {
                continue;
            }
            Player player = Bukkit.getPlayer(e.getKey());
            if (player == null) {
                continue;
            }
            if (!allowed(player, state)) {
                boolean banned = state.profile.banned().contains(player.getUniqueId());
                eject(
                        player,
                        state,
                        banned ? "world.housing.ejected_banned" : "world.housing.ejected_closed");
            } else {
                applyBorder(player, state.info);
                applyAmbience(player, state.profile);
            }
        }
    }

    /** Players currently inside the plot. */
    java.util.List<Player> playersIn(long plotId) {
        java.util.List<Player> out = new java.util.ArrayList<>();
        inside.forEach(
                (uuid, id) -> {
                    Player p = Bukkit.getPlayer(uuid);
                    if (id == plotId && p != null) {
                        out.add(p);
                    }
                });
        return out;
    }

    // ------------------------------------------------------------------ border

    /** /부두 경계: outlines the plot the player stands in (or their own) with particles. */
    void showBorder(Player player) {
        Optional<PlotState> s = store.stateAt(WorldKit.loc(player));
        if (s.isEmpty()) {
            s = Optional.ofNullable(store.ofOwner(player.getUniqueId()));
        }
        if (s.isEmpty() || !store.isHousingWorld(player.getWorld())) {
            kit.send(player, "world.housing.not_in_plot");
            return;
        }
        PlotState outlined = s.get();
        PlotInfo plot = outlined.info;
        boolean mine = plot.canBuild(player.getUniqueId());
        org.bukkit.Particle.DustOptions dust =
                new org.bukkit.Particle.DustOptions(
                        mine
                                ? org.bukkit.Color.fromRGB(0x7f, 0xd4, 0xff)
                                : org.bukkit.Color.fromRGB(0xff, 0x9a, 0x6a),
                        1.2f);
        double y = kit.balance().housingFloorY() + 1.1;
        int[] runs = {0};
        int seconds = kit.balance().b().integer("world.housing.border_seconds", 15);
        org.bukkit.scheduler.BukkitTask[] task = new org.bukkit.scheduler.BukkitTask[1];
        task[0] =
                kit.tasks()
                        .timer(
                                0,
                                10,
                                () -> {
                                    if (!player.isOnline()
                                            || !kit.worldId(player.getWorld()).equals(plot.world())
                                            || outlined.info.size() != plot.size()
                                            || ++runs[0] > seconds * 2) {
                                        task[0].cancel();
                                        return;
                                    }
                                    outline(player, plot, y, dust);
                                });
        kit.send(
                player,
                "world.housing.border_shown",
                Placeholder.unparsed("seconds", String.valueOf(seconds)));
    }

    private static void outline(
            Player player, PlotInfo plot, double y, org.bukkit.Particle.DustOptions dust) {
        double x0 = plot.minX();
        double z0 = plot.minZ();
        double x1 = plot.maxX() + 1;
        double z1 = plot.maxZ() + 1;
        World world = player.getWorld();
        for (double d = 0; d <= x1 - x0; d += 0.5) {
            for (double h : new double[] {0, 1.2}) {
                player.spawnParticle(
                        org.bukkit.Particle.DUST, new Location(world, x0 + d, y + h, z0), 1, dust);
                player.spawnParticle(
                        org.bukkit.Particle.DUST, new Location(world, x0 + d, y + h, z1), 1, dust);
            }
        }
        for (double d = 0; d <= z1 - z0; d += 0.5) {
            for (double h : new double[] {0, 1.2}) {
                player.spawnParticle(
                        org.bukkit.Particle.DUST, new Location(world, x0, y + h, z0 + d), 1, dust);
                player.spawnParticle(
                        org.bukkit.Particle.DUST, new Location(world, x1, y + h, z0 + d), 1, dust);
            }
        }
    }

    // ------------------------------------------------------------------ enter and leave

    private void update(Player player, @Nullable PlotState target) {
        UUID uuid = player.getUniqueId();
        Long current = inside.get(uuid);
        Long next = target == null ? null : target.info.plotId();
        if (java.util.Objects.equals(current, next)) {
            return;
        }
        if (target == null) {
            inside.remove(uuid);
            clearAmbience(player);
            return;
        }
        inside.put(uuid, next);
        applyBorder(player, target.info);
        enter(player, target);
    }

    private java.util.function.Consumer<Player> onEntry = p -> {};

    void onEntry(java.util.function.Consumer<Player> callback) {
        onEntry = callback;
    }

    private void enter(Player player, PlotState state) {
        // Movement can still be cancelled. Check the actual position on the next tick.
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    if (player.isOnline()
                                            && store.stateAt(WorldKit.loc(player))
                                                    .filter(state::equals)
                                                    .isPresent()) {
                                        kit.journey(player, "plot");
                                    }
                                    onEntry.accept(player);
                                });
        IslandStyle.prepare(player.getWorld(), state.info, kit.balance().housingFloorY());
        applyAmbience(player, state.profile);
        long now = System.currentTimeMillis();
        long[] last = lastTitle.get(player.getUniqueId());
        if (last != null && last[0] == state.info.plotId() && now - last[1] < TITLE_COOLDOWN_MS) {
            return;
        }
        lastTitle.put(player.getUniqueId(), new long[] {state.info.plotId(), now});
        var msg = kit.api().messages();
        String greeting = state.profile.greeting();
        Component title =
                msg.get(
                        "world.housing.enter_title",
                        Placeholder.unparsed("name", displayName(state)));
        Component subtitle =
                greeting.isEmpty()
                        ? msg.get(
                                "world.housing.enter_subtitle",
                                Placeholder.unparsed("owner", state.info.ownerName()),
                                Placeholder.unparsed("likes", String.valueOf(state.info.likes())),
                                Placeholder.unparsed(
                                        "visits", String.valueOf(state.profile.visits())))
                        : msg.get(
                                "world.housing.enter_greeting",
                                Placeholder.unparsed("greeting", greeting));
        player.showTitle(
                Title.title(
                        title,
                        subtitle,
                        Title.Times.times(
                                Duration.ofMillis(300),
                                Duration.ofMillis(2200),
                                Duration.ofMillis(600))));
        player.playSound(player, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.5f, 1.4f);
        kit.send(
                player,
                state.info.builders().isEmpty()
                        ? "world.housing.personal_exit_hint"
                        : "world.housing.fleet_exit_hint");
        // Fleet plots grow by sixteen blocks per level, starting at 48.
        if (!state.info.builders().isEmpty() && state.info.size() >= 192) {
            player.spawnParticle(
                    org.bukkit.Particle.GLOW,
                    player.getX(),
                    player.getY() + 1,
                    player.getZ(),
                    22,
                    1.8,
                    0.6,
                    1.8,
                    0.01);
        }
        countVisit(player, state);
    }

    private void countVisit(Player player, PlotState state) {
        UUID uuid = player.getUniqueId();
        if (state.info.isMember(uuid)) {
            return;
        }
        long plotId = state.info.plotId();
        var day = kit.api().time().gameDay();
        var _ =
                kit.api()
                        .database()
                        .async(c -> ProfileRepository.visit(c, plotId, uuid, day))
                        .thenAcceptAsync(
                                visits -> {
                                    if (visits < 0 || store.state(plotId).orElse(null) != state) {
                                        return;
                                    }
                                    state.profile = state.profile.withVisits(visits);
                                    Player owner = Bukkit.getPlayer(state.info.owner());
                                    if (owner != null) {
                                        kit.actionBar(
                                                owner,
                                                "world.housing.visitor",
                                                Placeholder.unparsed("name", player.getName()));
                                    }
                                },
                                kit.tasks().main());
    }

    private static void applyAmbience(Player player, PlotProfile profile) {
        if (profile.time() == PlotProfile.Time.DEFAULT) {
            player.resetPlayerTime();
        } else {
            player.setPlayerTime(profile.time().ticks, false);
        }
        var weather = profile.weather().type;
        if (weather == null) {
            player.resetPlayerWeather();
        } else {
            player.setPlayerWeather(weather);
        }
    }

    private void applyBorder(Player player, PlotInfo plot) {
        World world = player.getWorld();
        if (!kit.worldId(world).equals(plot.world())) return;
        var bounds = new PlotGrid.Bounds(plot.minX(), plot.minZ(), plot.maxX(), plot.maxZ());
        kit.api()
                .worldBorders()
                .request(
                        player,
                        WorldBorderService.Priority.WORLD_ENVIRONMENT,
                        new WorldBorderService.Border(
                                new Location(world, bounds.centerX(), 0, bounds.centerZ()),
                                bounds.sideLength(),
                                0));
    }

    private void clearAmbience(Player player) {
        kit.api().worldBorders().clear(player, WorldBorderService.Priority.WORLD_ENVIRONMENT);
        player.resetPlayerTime();
        player.resetPlayerWeather();
    }
}
