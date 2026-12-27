package wiki.creeper.harbor.world.housing;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.api.event.PlotLoadedEvent;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Restore the original mode on exit and refresh loaded players after a permissions change. */
final class DockModes implements Listener {
    private final WorldKit kit;
    private final PlotStore store;
    private final Map<UUID, GameMode> savedMode = new HashMap<>();

    DockModes(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    // ------------------------------------------------------------------ game mode

    private boolean housing(@Nullable World world) {
        return world != null && store.isHousingWorld(world);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        updateMode(event.getPlayer());
    }

    void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;
        // Player#getLocation can still point to the old block. Plot edges need not be chunk edges.
        if (housing(to.getWorld())) updateMode(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (housing(event.getTo().getWorld())) {
            Player player = event.getPlayer();
            var _ = kit.tasks().later(1, () -> updateMode(player));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        if (housing(event.getRespawnLocation().getWorld())) {
            Player player = event.getPlayer();
            var _ = kit.tasks().later(1, () -> updateMode(player));
        }
    }

    @EventHandler
    public void onPlotLoaded(PlotLoadedEvent event) {
        refreshModes(event.plot());
    }

    void refreshModes(PlotInfo plot) {
        World world = kit.bukkitWorld(plot.world());
        if (world == null || !housing(world)) return;
        for (Player player : world.getPlayers()) {
            Location at = WorldKit.loc(player);
            if (plot.contains(plot.world(), at.getX(), at.getZ())) updateMode(player, at);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        GameMode mode = savedMode.remove(player.getUniqueId());
        if (mode != null && player.getGameMode() != GameMode.SPECTATOR) {
            player.setGameMode(mode);
        }
    }

    /**
     * Housing world: survival inside a plot the player may build in, otherwise adventure mode. The
     * original mode is restored on leaving.
     */
    void updateMode(Player player) {
        if (player.isOnline()) updateMode(player, WorldKit.loc(player));
    }

    private void updateMode(Player player, Location at) {
        UUID uuid = player.getUniqueId();
        GameMode current = player.getGameMode();
        // Leave the camera and the saved mode alone while a cutscene owns spectator mode.
        if (current != GameMode.SURVIVAL && current != GameMode.ADVENTURE) return;
        if (!housing(at.getWorld())) {
            GameMode saved = savedMode.remove(uuid);
            if (saved != null) {
                player.setGameMode(saved);
            }
            return;
        }
        savedMode.putIfAbsent(uuid, current);
        Optional<PlotState> s = store.stateAt(at);
        GameMode wanted =
                s.isPresent()
                                && PlotPresence.allowed(player, s.get())
                                && PlotAccess.can(player, s.get().info, PlotPermission.BUILD)
                        ? GameMode.SURVIVAL
                        : GameMode.ADVENTURE;
        if (current != wanted) {
            player.setGameMode(wanted);
        }
    }
}
