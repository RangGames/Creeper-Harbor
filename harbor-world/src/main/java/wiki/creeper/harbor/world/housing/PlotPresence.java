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
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Who is standing in which plot (proposed). Entering a plot shows its name and greeting, applies
 * the plot's personal time and weather and counts the visit (once a day per visitor). Players who
 * may not enter (banned, or the visit policy excludes them) are stopped at the edge; one who is
 * already inside, for example after a ban, is put on the road south of the plot. Main thread only.
 */
final class PlotPresence implements Listener {

    private final WorldKit kit;
    private final PlotStore store;
    private final Map<UUID, Long> inside = new HashMap<>();

    /** Last plot whose title a player saw, and when (no title spam along a plot edge). */
    private final Map<UUID, long[]> lastTitle = new HashMap<>();

    private static final long TITLE_COOLDOWN_MS = 30_000;

    PlotPresence(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    // ------------------------------------------------------------------ rules

    /** Whether the player may be inside the plot (bans first, then the visit policy). */
    static boolean allowed(Player player, PlotState state) {
        if (player.hasPermission("harbor.world.bypass")) {
            return true;
        }
        UUID uuid = player.getUniqueId();
        if (state.profile.banned().contains(uuid) && !state.info.owner().equals(uuid)) {
            return false;
        }
        return PlotAccess.can(player, state.info, PlotPermission.VISIT);
    }

    /** Road south of the plot's cell, facing the plot. */
    Location road(World world, PlotInfo plot) {
        int cell = kit.balance().housingCell();
        double x = (plot.minX() + plot.maxX() + 1) / 2.0;
        double z = (double) plot.gridZ() * cell + cell + 0.5;
        return new Location(world, x, kit.balance().housingFloorY() + 1, z, 180, 0);
    }

    /** Puts the player on the road outside the plot. */
    void eject(Player player, PlotState state, String reason) {
        World world = player.getWorld();
        inside.remove(player.getUniqueId());
        clearAmbience(player);
        var _ =
                player.teleportAsync(
                        road(world, state.info), PlayerTeleportEvent.TeleportCause.PLUGIN);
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
        if (target.isPresent() && !allowed(player, target.get())) {
            PlotInfo plot = target.get().info;
            if (plot.contains(plot.world(), from.getX(), from.getZ())) {
                // Already inside (the plot finished loading after they walked in): out to the road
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
        update(player, target.orElse(null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        var _ = kit.tasks().later(2, () -> recheck(player));
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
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
        enter(player, target);
    }

    private void enter(Player player, PlotState state) {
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

    private static void clearAmbience(Player player) {
        player.resetPlayerTime();
        player.resetPlayerWeather();
    }
}
