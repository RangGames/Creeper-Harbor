package wiki.creeper.harbor.world.housing;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;

/** Keep a death on the dock server from falling through to its flat transfer world. */
final class DockSafety implements Listener {
    private final WorldKit kit;
    private final DockRequests requests;
    private final PlotStore store;
    private final HousingReturn returns;
    private final Map<UUID, Long> deaths = new HashMap<>();

    DockSafety(WorldKit kit, PlotStore store, HousingReturn returns, DockRequests requests) {
        this.requests = requests;
        this.kit = kit;
        this.store = store;
        this.returns = returns;
    }

    boolean staging(World world) {
        return (world.getName().equals("island_port")
                        || (kit.api().infra().serverId().equals("island")
                                && world.getKey()
                                        .equals(org.bukkit.NamespacedKey.minecraft("overworld"))))
                && HousingWorld.hostedHere(kit);
    }

    private @Nullable Location waiting;

    // Reserve one sealed, unlit cell above the transfer flat. Never edit a housing plot.
    static boolean shell(int x, int y, int z) {
        return Math.max(Math.max(Math.abs(x), Math.abs(z)), Math.abs(y)) == 7;
    }

    @Nullable Location prepareWaiting(World world) {
        if (!staging(world)) return null;
        Location center = new Location(world, 8.5, 248, 8.5);
        var pending = new java.util.LinkedHashMap<org.bukkit.block.Block, Material>();
        for (int x = -7; x <= 7; x++)
            for (int y = -7; y <= 7; y++)
                for (int z = -7; z <= 7; z++) {
                    Material type =
                            shell(x, y, z)
                                    ? Material.BLACK_CONCRETE
                                    : y == -1 && Math.abs(x) <= 1 && Math.abs(z) <= 1
                                            ? Material.BARRIER
                                            : Material.AIR;
                    var block = world.getBlockAt(8 + x, 248 + y, 8 + z);
                    if (block.getType() != type) {
                        if (!block.getType().isAir())
                            throw new IllegalStateException("Occupied dock waiting cell: " + block);
                        if (type != Material.AIR) pending.put(block, type);
                    }
                }
        pending.forEach((block, type) -> block.setType(type, false));
        waiting = center;
        return center.clone();
    }

    boolean enterWaiting(Player player) {
        Location target = waiting;
        if (target == null) return false;
        Location at = WorldKit.loc(player);
        if (target.getWorld().equals(at.getWorld()) && target.distanceSquared(at) < 0.01)
            return true;
        return player.teleport(target.clone());
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (waiting != null && event.getEntity().getWorld().equals(waiting.getWorld()))
            event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (staging(event.getEntity().getWorld())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && staging(p.getWorld()))
            event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (staging(event.getPlayer().getWorld())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (staging(event.getBlock().getWorld())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (staging(event.getBlock().getWorld())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onWaitingMove(PlayerMoveEvent event) {
        Location target = waiting;
        if (target == null
                || event instanceof PlayerTeleportEvent
                || !event.hasChangedPosition()
                || !target.getWorld().equals(event.getTo().getWorld())) return;
        if (target.distanceSquared(event.getTo()) > 0.04) event.setCancelled(true);
    }

    void feed(Player p) {
        if (!store.isHousingWorld(p.getWorld())
                || !p.isOnline()
                || p.isDead()
                || kit.api().players().frozen(p.getUniqueId())) return;
        if (p.getFoodLevel() < 20) p.setFoodLevel(20);
        if (p.getSaturation() < 5) p.setSaturation(5);
        p.setExhaustion(0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p
                && store.isHousingWorld(p.getWorld())
                && event.getFoodLevel() < 20) {
            event.setCancelled(true);
            feed(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExhaustion(EntityExhaustionEvent event) {
        if (event.getEntity() instanceof Player p && store.isHousingWorld(p.getWorld()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        if (staging(p.getWorld())
                || (event.getCause() == EntityDamageEvent.DamageCause.FALL
                        && store.isHousingWorld(p.getWorld()))) {
            event.setCancelled(true);
        } else if (event.getCause() == EntityDamageEvent.DamageCause.SUFFOCATION
                && store.isHousingWorld(p.getWorld())) {
            // Existing players may reconnect inside a wall built after their last visit.
            event.setCancelled(true);
            var target = landing(p, cellId(WorldKit.loc(p)));
            if (target != null && staging(target.getWorld())) returns.leave(p);
            else if (target != null) {
                var _ = p.teleportAsync(target);
            }
        } else if (event.getCause() == EntityDamageEvent.DamageCause.STARVATION
                && store.isHousingWorld(p.getWorld())) {
            event.setCancelled(true);
            feed(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        rememberDeath(event.getEntity());
    }

    void rememberDeath(Player p) {
        if (!store.isHousingWorld(p.getWorld())) return;
        // A swimmer may have left the plot bounds but still be in the same ocean cell.
        deaths.put(p.getUniqueId(), cellId(WorldKit.loc(p)));
    }

    private long cellId(Location at) {
        var cell = PlotGrid.cellAt(at.getX(), at.getZ(), kit.balance().housingCell());
        return PlotGrid.index(cell.x(), cell.z());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        deaths.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        if (event.getRespawnReason() != PlayerRespawnEvent.RespawnReason.DEATH) return;
        Player p = event.getPlayer();
        if (!deaths.containsKey(p.getUniqueId())
                && !store.isHousingWorld(p.getWorld())
                && !staging(p.getWorld())) return;
        Location landing = landing(p, deaths.remove(p.getUniqueId()));
        if (landing != null) event.setRespawnLocation(landing);
        var _ =
                kit.tasks()
                        .later(
                                2,
                                () -> {
                                    if (!p.isOnline() || p.isDead()) return;
                                    if (staging(p.getWorld())) {
                                        returns.leave(p);
                                    } else if (store.isHousingWorld(p.getWorld())) {
                                        feed(p);
                                        p.setRemainingAir(p.getMaximumAir());
                                        p.setFallDistance(0);
                                    }
                                });
    }

    private @Nullable Location landing(Player p, @Nullable Long cell) {
        World world = kit.bukkitWorld(store.worldId());
        if (world != null) {
            var current =
                    cell != null
                            ? store.state(cell).orElse(null)
                            : store.isHousingWorld(p.getWorld())
                                    ? store.state(cellId(WorldKit.loc(p))).orElse(null)
                                    : null;
            var own = store.ofOwner(p.getUniqueId());
            Location target = forPlot(p, world, current);
            if (target == null && own != null && !own.equals(current))
                target = forPlot(p, world, own);
            if (target != null) return target;
        }
        // No accessible safe plot. Use a checked surface only while returning to Play.
        for (World w : Bukkit.getWorlds()) {
            if (staging(w)) return surface(w);
        }
        return null;
    }

    private @Nullable Location forPlot(
            Player p, World world, HousingManager.@Nullable PlotState state) {
        if (state == null
                || state.info.theme().equals("default")
                || !PlotPresence.allowed(p, state)) return null;
        return find(world, state.info, kit.balance().housingFloorY() + 1);
    }

    static @Nullable Location find(World w, PlotInfo plot, int floor) {
        int x = (int) Math.floor(plot.spawnX()),
                y = (int) Math.floor(plot.spawnY()),
                z = (int) Math.floor(plot.spawnZ());
        if (plot.contains(plot.world(), x, z)) {
            Location target = near(w, plot, x, y, z, plot.spawnYaw());
            if (target != null) return target;
        }
        int cx = Math.floorDiv(plot.minX() + plot.maxX() + 1, 2);
        int cz = Math.floorDiv(plot.minZ() + plot.maxZ() + 1, 2);
        var pier = near(w, plot, cx, floor, cz + 12, 180);
        return pier != null ? pier : near(w, plot, cx, floor, cz, 180);
    }

    private static @Nullable Location near(World w, PlotInfo plot, int x, int y, int z, float yaw) {
        if (!plot.contains(plot.world(), x, z)
                || y < w.getMinHeight() + 1
                || y >= w.getMaxHeight() - 1) return null;
        // Probe the actual blocks, not a height map that could choose the roof or a tree.
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int bx = x + dx, bz = z + dz;
                    if (!plot.contains(plot.world(), bx, bz)) continue;
                    if (r > 0 && !w.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                    for (int dy : new int[] {0, 1, -1, 2, -2}) {
                        Location at = new Location(w, bx + 0.5, y + dy, bz + 0.5, yaw, 0);
                        if (safe(at)) return at;
                    }
                }
        }
        return null;
    }

    static boolean safe(Location at) {
        World w = at.getWorld();
        if (w == null
                || at.getBlockY() <= w.getMinHeight()
                || at.getBlockY() + 1 >= w.getMaxHeight()
                || !w.getWorldBorder().isInside(at)) return false;
        var feet = at.getBlock();
        if (!feet.getType().isAir() || !feet.getRelative(BlockFace.UP).getType().isAir())
            return false;
        var floor = feet.getRelative(BlockFace.DOWN);
        return switch (floor.getType()) {
            case MAGMA_BLOCK,
                    CACTUS,
                    CAMPFIRE,
                    SOUL_CAMPFIRE,
                    POWDER_SNOW,
                    BARRIER,
                    POINTED_DRIPSTONE,
                    FIRE,
                    SOUL_FIRE ->
                    false;
            default ->
                    !floor.isLiquid()
                            && floor.getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.FULL);
        };
    }

    private static @Nullable Location surface(World w) {
        var spawn = w.getSpawnLocation();
        var at =
                new Location(
                        w,
                        spawn.getBlockX() + 0.5,
                        w.getHighestBlockYAt(spawn) + 1,
                        spawn.getBlockZ() + 0.5);
        return safe(at) ? at : null;
    }

    void returnIfWaiting(Player player) {
        if (player.isOnline() && staging(player.getWorld()) && !DockDirectory.browsing(player))
            returns.leave(player);
    }

    private void checkWaiting(Player player) {
        if (!player.isOnline() || !staging(player.getWorld())) return;
        if (wiki.creeper.harbor.core.gui.Menu.anyOpen(player)
                || requests.busy(player.getUniqueId())) {
            var _ = kit.tasks().later(200, () -> checkWaiting(player));
        } else returns.leave(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        var p = event.getPlayer();
        var _ = kit.tasks().later(600, () -> checkWaiting(p));
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    if (!p.isOnline() || p.isDead()) return;
                                    if (staging(p.getWorld())) enterWaiting(p);
                                    feed(p);
                                });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        feed(event.getPlayer());
    }
}
