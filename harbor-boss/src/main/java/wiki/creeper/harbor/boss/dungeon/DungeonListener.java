package wiki.creeper.harbor.boss.dungeon;

import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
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

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty() || !p.getWorld().equals(run.get().world)) {
            return;
        }
        if (run.get().state != DungeonRun.State.RUNNING) {
            event.setCancelled(true);
            return;
        }
        if (mgr.encounters.inEncounter(p.getUniqueId())) {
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

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty() || run.get().state == DungeonRun.State.ENDING) {
            return;
        }
        event.setRespawnLocation(run.get().current().spawn());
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
        if (DialogClicks.consumed(event)) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Player p = event.getPlayer();
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty() || run.get().state != DungeonRun.State.RUNNING) {
            return;
        }
        Location at = block.getLocation();
        if (at.equals(run.get().chest)) {
            event.setCancelled(true);
            mgr.treasure(run.get(), p);
            return;
        }
        if (mgr.rooms.press(run.get(), p, at)) {
            event.setCancelled(true);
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

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        mgr.world.reload();
    }
}
