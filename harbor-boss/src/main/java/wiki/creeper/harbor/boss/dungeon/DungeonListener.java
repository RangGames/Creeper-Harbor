package wiki.creeper.harbor.boss.dungeon;

import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;

/**
 * Dungeon world rules: lethal damage costs a life instead of death, glyph and chest clicks, mob
 * deaths (no drops), the world is not editable, quitting and rejoining, leaving the world.
 */
public final class DungeonListener implements Listener {

    /** Permission to edit blocks in the dungeon world (building rooms by hand). */
    static final String BUILD_PERMISSION = "harbor.admin.dungeon.build";

    private final DungeonManager mgr;

    public DungeonListener(DungeonManager mgr) {
        this.mgr = mgr;
    }

    /** Crossing a gate, a cell boundary, or entering the world must use the same authorization. */
    private boolean mayEnter(Player player, Location to) {
        if (!mgr.isDungeonWorld(to.getWorld())) {
            return true;
        }
        DungeonRun run = mgr.runOf(player.getUniqueId()).orElse(null);
        return run == null
                ? player.hasPermission(BUILD_PERMISSION)
                : DungeonAccess.allowed(run, player, to);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!mayEnter(event.getPlayer(), event.getTo())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.hasChangedBlock() && !mayEnter(event.getPlayer(), event.getTo())) {
            event.setCancelled(true);
        }
    }

    private boolean owns(Player player, String tag) {
        DungeonRun run = mgr.runOf(player.getUniqueId()).orElse(null);
        return run != null
                && tag.equals(run.id.toString())
                && DungeonAccess.participating(run, player);
    }

    /** Resolve projectile owners before the lethal damage listener can charge shared lives. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCombat(EntityDamageByEntityEvent event) {
        Entity victim = event.getEntity();
        if (!mgr.isDungeonWorld(victim.getWorld())) {
            return;
        }
        Entity source = event.getDamageSource().getCausingEntity();
        if (source == null) {
            source = event.getDamager();
        }
        if (source instanceof Projectile projectile
                && projectile.getShooter() instanceof Entity shooter) {
            source = shooter;
        }
        if (victim instanceof Player player) {
            String attacker =
                    source.getPersistentDataContainer()
                            .get(DungeonManager.RUN_KEY, PersistentDataType.STRING);
            if (source instanceof Player || (attacker != null && !owns(player, attacker))) {
                event.setCancelled(true);
            }
            return;
        }
        String target =
                victim.getPersistentDataContainer()
                        .get(DungeonManager.RUN_KEY, PersistentDataType.STRING);
        if (target != null && (!(source instanceof Player player) || !owns(player, target))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() == null) {
            return;
        }
        String tag =
                event.getEntity()
                        .getPersistentDataContainer()
                        .get(DungeonManager.RUN_KEY, PersistentDataType.STRING);
        if (tag != null && (!(event.getTarget() instanceof Player player) || !owns(player, tag))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty()) {
            if (mgr.isDungeonWorld(p.getWorld()) && !p.hasPermission(BUILD_PERMISSION)) {
                event.setCancelled(true);
            }
            return;
        }
        if (!p.getWorld().equals(run.get().world)) {
            return;
        }
        DungeonRun.Member m = run.get().members.get(p.getUniqueId());
        if (run.get().state != DungeonRun.State.RUNNING || m == null || !m.online) {
            event.setCancelled(true);
            return;
        }
        if (mgr.inBossFight(run.get(), p)) {
            return; // the boss fight handles lethal hits (back onto the deck)
        }
        if (event.getFinalDamage() >= p.getHealth()) {
            event.setCancelled(true);
            mgr.downed(run.get(), p);
        }
    }

    /** Fallback for deaths that skip the damage event (/kill): keep everything, lose a life. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty()) {
            return;
        }
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    // Supply a fallback before EncounterListener (HIGH) selects the deck for retained crew.
    @EventHandler(priority = EventPriority.NORMAL)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty() || run.get().state == DungeonRun.State.ENDING) {
            return;
        }
        event.setRespawnLocation(run.get().current().spawn());
        if (mgr.inBossFight(run.get(), p)) {
            return;
        }
        mgr.later(
                1,
                () -> {
                    if (p.isOnline()) {
                        mgr.downed(run.get(), p);
                    }
                });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !mgr.isDungeonWorld(block.getWorld())) {
            return;
        }
        Player p = event.getPlayer();
        DungeonRun run = mgr.runOf(p.getUniqueId()).orElse(null);
        Location at = block.getLocation();
        if (run == null) {
            if (!p.hasPermission(BUILD_PERMISSION) || block.getType() == Material.CHEST) {
                event.setCancelled(true);
            }
            return;
        }
        if (!DungeonAccess.participating(run, p) || !DungeonAccess.allowed(run, p, at)) {
            event.setCancelled(true);
            return;
        }
        boolean chest = at.equals(run.chest) || run.bonusChests.containsKey(at);
        if (chest || block.getType() == Material.CHEST || run.glyphAt.containsKey(at)) {
            event.setCancelled(true);
            if (event.getHand() != EquipmentSlot.HAND || DialogClicks.consumed(event)) {
                return;
            }
            if (chest) {
                mgr.treasure(run, p, at);
            } else {
                mgr.rooms.press(run, p, at);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (mgr.isDungeonWorld(event.getBlock().getWorld())
                && !event.getPlayer().hasPermission(BUILD_PERMISSION)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (mgr.isDungeonWorld(event.getBlock().getWorld())
                && !event.getPlayer().hasPermission(BUILD_PERMISSION)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (mgr.isDungeonWorld(event.getBlock().getWorld())
                && !event.getPlayer().hasPermission(BUILD_PERMISSION)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketFillEvent event) {
        if (mgr.isDungeonWorld(event.getBlock().getWorld())
                && !event.getPlayer().hasPermission(BUILD_PERMISSION)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (mgr.isDungeonWorld(event.getEntity().getWorld())) {
            event.blockList().clear();
        }
    }

    /** Dungeon mobs drop nothing (loot comes from the treasure chest). */
    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        Entity e = event.getEntity();
        if (e.getPersistentDataContainer().has(DungeonManager.RUN_KEY, PersistentDataType.STRING)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    /** An entity removed without a death event is not a valid kill. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent event) {
        Entity mob = event.getEntity();
        String owner =
                mob.getPersistentDataContainer()
                        .get(DungeonManager.RUN_KEY, PersistentDataType.STRING);
        if (owner == null) {
            return;
        }
        for (DungeonRun run : mgr.runs()) {
            if (owner.equals(run.id.toString())) {
                run.mobs.remove(mob.getUniqueId());
                run.mobHome.remove(mob.getUniqueId());
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        mgr.quit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        mgr.later(
                5,
                () -> {
                    if (p.isOnline()) {
                        mgr.join(p);
                    }
                });
    }

    /**
     * A member who left the dungeon world some other way (another plugin, admin) leaves the run.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty()
                || !event.getFrom().equals(run.get().world)
                || run.get().state == DungeonRun.State.ENDING) {
            return;
        }
        mgr.leave(run.get(), p.getUniqueId(), false);
        p.removePotionEffect(org.bukkit.potion.PotionEffectType.WATER_BREATHING);
        mgr.messages().send(p, "dungeon.leave.left");
        if (run.get().members.isEmpty()) {
            mgr.end(run.get(), DungeonEndEvent.Result.FAILED, "dungeon.end.empty", true);
        }
    }

    // No flowing water may enter an air bell, a neighboring room under construction or a dry deck.
    @EventHandler(ignoreCancelled = true)
    public void onFlow(org.bukkit.event.block.BlockFromToEvent event) {
        if (event.getBlock().getType() == org.bukkit.Material.WATER
                && mgr.isDungeonWorld(event.getBlock().getWorld())) event.setCancelled(true);
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        mgr.entrance.remove();
        mgr.world.reload();
        mgr.warmup();
    }
}
