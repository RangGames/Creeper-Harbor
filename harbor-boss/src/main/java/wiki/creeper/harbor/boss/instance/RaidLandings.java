package wiki.creeper.harbor.boss.instance;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.core.task.Tasks;

/** A berth survives ship removal, keeping late arrivals and returning crews above the water. */
final class RaidLandings implements Listener {
    private record Berth(Location center, int index) {
        Location target() {
            var p = RaidLayout.berth(index);
            Location at = center.getBlock().getLocation().add(p.x() + 0.5, p.y(), p.z() + 0.5);
            at.setYaw(180);
            return at;
        }

        boolean contains(Location at, boolean fighting) {
            if (!center.getWorld().equals(at.getWorld())) return false;
            double x = at.getX() - center.getBlockX(), z = at.getZ() - center.getBlockZ();
            if (fighting) return Math.abs(x) < 64 && Math.abs(z) < 64;
            double y = at.getY() - center.getBlockY();
            return x >= -8 && x < 9 && z >= 36 && z < 46 && y >= 0.9 && y <= 6;
        }
    }

    private final Map<UUID, Berth> berths = new HashMap<>();
    private final Tasks tasks;
    private final EncounterManager encounters;

    RaidLandings(Tasks tasks, EncounterManager encounters) {
        this.tasks = tasks;
        this.encounters = encounters;
    }

    private static boolean dedicated(World w) {
        return w.getName().equals(RaidScenery.WORLD);
    }

    CompletableFuture<Boolean> arrive(Reservation reservation, Player player, Location center) {
        if (!RaidScenery.dedicated(reservation.def)) return CompletableFuture.completedFuture(true);
        UUID id = player.getUniqueId();
        Berth berth = new Berth(center.clone(), reservation.party.indexOf(id));
        berths.put(id, berth);
        return land(player, berth);
    }

    @SuppressWarnings("ReferenceEquality") // A fresh reservation may reuse identical coordinates.
    private CompletableFuture<Boolean> land(Player p, Berth berth) {
        Location at = berth.target();
        UUID id = p.getUniqueId();
        if (p.isInsideVehicle()) p.leaveVehicle();
        p.setFallDistance(0);
        return at.getWorld()
                .getChunkAtAsync(at)
                .thenApplyAsync(
                        chunk -> {
                            if (chunk == null
                                    || !p.isOnline()
                                    || p.isDead()
                                    || berths.get(id) != berth
                                    || encounters.inEncounter(id)) return false;
                            var floor = at.getBlock().getRelative(0, -1, 0);
                            if (!floor.getType().isSolid()
                                    || !at.getBlock().isPassable()
                                    || !at.getBlock().getRelative(0, 1, 0).isPassable())
                                return false;
                            // The destination chunk is already available; stale callbacks may never
                            // teleport.
                            return p.teleport(at) && berth.contains(BossItems.loc(p), false);
                        },
                        tasks.main())
                .orTimeout(15, TimeUnit.SECONDS);
    }

    void returnToPier(Player player) {
        Berth b = berths.get(player.getUniqueId());
        if (b != null && dedicated(player.getWorld())) {
            var _ = land(player, b);
        }
    }

    boolean occupied(Location center) {
        return berths.values().stream().anyMatch(b -> center.equals(b.center()));
    }

    void release(UUID id) {
        berths.remove(id);
    }

    boolean present(Reservation r, Player player) {
        if (!RaidScenery.dedicated(r.def)) return true;
        Berth b = berths.get(player.getUniqueId());
        return b != null && b.contains(BossItems.loc(player), false);
    }

    private boolean allowed(Player p, Location to) {
        if (!dedicated(to.getWorld())) return true;
        UUID id = p.getUniqueId();
        Berth b = berths.get(id);
        return b != null
                ? b.contains(to, encounters.inEncounter(id))
                : p.hasPermission("harbor.admin.boss.debug");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void move(PlayerMoveEvent e) {
        if (e.hasChangedBlock() && !allowed(e.getPlayer(), e.getTo())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        if (dedicated(e.getFrom().getWorld())
                && berths.containsKey(e.getPlayer().getUniqueId())
                && !dedicated(e.getTo().getWorld())) {
            e.setCancelled(true);
            return;
        }
        if (!allowed(e.getPlayer(), e.getTo())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void damage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p
                && dedicated(p.getWorld())
                && !encounters.onBattlefield(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void portal(PlayerPortalEvent event) {
        if (dedicated(event.getFrom().getWorld()) || dedicated(event.getTo().getWorld())) {
            event.setCancelled(true);
        }
    }

    // Direct health changes can skip EntityDamageEvent during landing, reconnect or return.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if (!dedicated(event.getPlayer().getWorld())) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
    }

    /** EncounterListener overrides this fallback with the deck for active combatants. */
    @EventHandler(priority = EventPriority.LOW)
    public void respawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Berth berth = berths.get(p.getUniqueId());
        if (berth != null && dedicated(p.getWorld())) event.setRespawnLocation(berth.target());
    }

    @EventHandler(ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent e) {
        if (dedicated(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        if (dedicated(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void empty(PlayerBucketEmptyEvent e) {
        if (dedicated(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent e) {
        if (dedicated(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void explode(BlockExplodeEvent e) {
        if (dedicated(e.getBlock().getWorld())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void explode(EntityExplodeEvent e) {
        if (dedicated(e.getLocation().getWorld())) e.blockList().clear();
    }
}
