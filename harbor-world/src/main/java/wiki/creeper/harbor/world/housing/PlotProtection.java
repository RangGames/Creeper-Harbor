package wiki.creeper.harbor.world.housing;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.util.BoundingBox;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Plot protection (housing world). Block place/break/interact, pistons, liquid flow, explosions and
 * entity spawns are confined to the plot bounds. Limits of 30 entities · 20 redstone components
 * (plugin decor Display·Interaction excluded). The redstone count is saved write-behind. Main
 * thread only.
 */
public final class PlotProtection implements Listener {

    private static final Set<Material> REDSTONE =
            EnumSet.of(
                    Material.REDSTONE_WIRE,
                    Material.REPEATER,
                    Material.COMPARATOR,
                    Material.PISTON,
                    Material.STICKY_PISTON,
                    Material.OBSERVER,
                    Material.DISPENSER,
                    Material.DROPPER,
                    Material.HOPPER,
                    Material.REDSTONE_TORCH,
                    Material.REDSTONE_WALL_TORCH,
                    Material.REDSTONE_LAMP,
                    Material.DAYLIGHT_DETECTOR,
                    Material.TARGET,
                    Material.LEVER,
                    Material.TRIPWIRE_HOOK,
                    Material.SCULK_SENSOR);

    private final WorldKit kit;
    private final PlotStore store;

    PlotProtection(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    private boolean allowedAt(Player player, Location at) {
        if (player.hasPermission("harbor.world.bypass")) {
            return true;
        }
        Optional<PlotState> s = store.stateAt(at);
        if (s.isEmpty() || s.get().info.theme().equals("default")) return false;
        PlotInfo plot = s.get().info;
        int floor = kit.balance().housingFloorY();
        if (at.getBlockY() >= floor
                && at.getBlockY() <= floor + 2
                && at.getBlockX() == (int) Math.floor(plot.spawnX())
                && at.getBlockZ() == (int) Math.floor(plot.spawnZ())
                && plot.spawnY() == floor + 1) return false;
        return PlotAccess.can(player, plot, PlotPermission.BUILD);
    }

    private boolean housing(@Nullable World world) {
        return world != null && store.isHousingWorld(world);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!housing(block.getWorld())) {
            return;
        }
        Player player = event.getPlayer();
        if ((player.getGameMode() == org.bukkit.GameMode.SURVIVAL && !DockBag.active(player))
                || kit.api().players().frozen(player.getUniqueId())
                || !allowedAt(player, block.getLocation())
                || (event instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi
                        && multi.getReplacedBlockStates().stream()
                                .anyMatch(b -> !allowedAt(player, b.getLocation())))) {
            event.setCancelled(true);
            kit.actionBar(player, "world.housing.no_build");
            return;
        }
        if (REDSTONE.contains(block.getType())) {
            Optional<PlotState> s = store.stateAt(block.getLocation());
            if (s.isPresent()) {
                if (s.get().redstone >= kit.balance().housingRedstoneLimit()) {
                    event.setCancelled(true);
                    kit.actionBar(
                            player,
                            "world.housing.redstone_limit",
                            Placeholder.unparsed(
                                    "limit", String.valueOf(kit.balance().housingRedstoneLimit())));
                    return;
                }
                s.get().redstone++;
                saveRedstone(s.get());
            }
        }
    }

    private record Pending(Block block, DockTool.Mode mode, org.bukkit.scheduler.BukkitTask task) {}

    private final java.util.Map<java.util.UUID, Pending> pending = new java.util.HashMap<>();

    private void clear(Player player) {
        var old = pending.remove(player.getUniqueId());
        if (old != null) old.task().cancel();
    }

    @EventHandler
    public void abort(org.bukkit.event.block.BlockDamageAbortEvent event) {
        var old = pending.get(event.getPlayer().getUniqueId());
        if (old != null && old.block().equals(event.getBlock())) clear(event.getPlayer());
    }

    @EventHandler
    public void changed(org.bukkit.event.player.PlayerItemHeldEvent event) {
        clear(event.getPlayer());
    }

    // Native tool rules handle all positive hardnesses. Vanilla instantly breaks zero-hardness
    // blocks even with a slow tool, so defer just those and check aim and permissions again.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTool(org.bukkit.event.block.BlockDamageEvent event) {
        Player player = event.getPlayer();
        if (!DockTool.matches(event.getItemInHand())) {
            if (!pending.isEmpty()) clear(player);
            return;
        }
        Block block = event.getBlock();
        if (!housing(block.getWorld())
                || !DockBag.active(player)
                || kit.api().players().frozen(player.getUniqueId())
                || !allowedAt(player, block.getLocation())) {
            event.setCancelled(true);
            clear(player);
            return;
        }
        var mode = DockTool.mode(event.getItemInHand());
        var old = pending.get(player.getUniqueId());
        if (old != null && (!old.block().equals(block) || old.mode() != mode)) clear(player);
        if (player.getGameMode() != org.bukkit.GameMode.SURVIVAL
                || block.isLiquid()
                || block.getType().getHardness() < 0) return;
        if (mode == DockTool.Mode.INSTANT) {
            event.setInstaBreak(true);
            return;
        }
        if (block.getType().getHardness() != 0) return;
        event.setCancelled(true);
        var id = player.getUniqueId();
        if (pending.containsKey(id)) return;
        var data = block.getBlockData();
        var task =
                kit.tasks()
                        .later(
                                mode.ticks,
                                () -> {
                                    pending.remove(id);
                                    if (!player.isOnline()
                                            || player.isDead()
                                            || player.getGameMode() != org.bukkit.GameMode.SURVIVAL
                                            || !player.getWorld().equals(block.getWorld())
                                            || !DockBag.active(player)
                                            || kit.api().players().frozen(id)) return;
                                    var held = player.getInventory().getItemInMainHand();
                                    if (!DockTool.matches(held)
                                            || DockTool.mode(held) != mode
                                            || !block.equals(player.getTargetBlockExact(5))
                                            || !data.equals(block.getBlockData())
                                            || !allowedAt(player, block.getLocation())) return;
                                    var _ = player.breakBlock(block);
                                });
        pending.put(id, new Pending(block, mode, task));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!housing(block.getWorld())) {
            return;
        }
        if (!allowedAt(event.getPlayer(), block.getLocation())) {
            event.setCancelled(true);
            kit.actionBar(event.getPlayer(), "world.housing.no_build");
            return;
        }
        if (event.getPlayer().getGameMode() == org.bukkit.GameMode.SURVIVAL
                && (!DockBag.active(event.getPlayer())
                        || kit.api().players().frozen(event.getPlayer().getUniqueId()))) {
            event.setCancelled(true);
            return;
        }
        if (block.getState(false) instanceof org.bukkit.block.Container container
                && !container.getInventory().isEmpty()) {
            event.setCancelled(true);
            kit.actionBar(event.getPlayer(), "world.decor.empty_container");
            return;
        }
        if (DockMaterials.furnitureCheck(kit, event)) return;
        block = DockMaterials.anchor(block);
        var placed =
                kit.key(
                        "d_"
                                + (block.getX() & 15)
                                + "_"
                                + block.getY()
                                + "_"
                                + (block.getZ() & 15));
        if (!block.getChunk().getPersistentDataContainer().has(placed)
                && event.getPlayer().getGameMode() == org.bukkit.GameMode.SURVIVAL
                && (!event.isDropItems()
                        || (DockMaterials.lookup(kit, block.getType()).isEmpty()
                                && block.getDrops(
                                                event.getPlayer()
                                                        .getInventory()
                                                        .getItemInMainHand(),
                                                event.getPlayer())
                                        .isEmpty()))) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("이 도구로는 블록을 회수할 수 없어요. 알맞은 도구로 다시 시도하세요.");
            return;
        }
        if (REDSTONE.contains(block.getType())) {
            store.stateAt(block.getLocation())
                    .ifPresent(
                            s -> {
                                s.redstone = Math.max(0, s.redstone - 1);
                                saveRedstone(s);
                            });
        }
    }

    private void saveRedstone(PlotState s) {
        long id = s.info.plotId();
        int count = s.redstone;
        kit.api()
                .writeBehind()
                .enqueue(
                        "world:plot:" + id + ":redstone",
                        c -> HousingRepository.updateRedstone(c, id, count));
    }

    // Purpur 26.4.1 exposes its block interaction check only through this legacy API.
    @SuppressWarnings("deprecation")
    private static boolean inertSupport(Block block) {
        return !block.isReplaceable()
                && !block.getType().isInteractable()
                && !(block.getState(false) instanceof org.bukkit.block.TileState);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null
                || !housing(block.getWorld())
                || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (!allowedAt(event.getPlayer(), block.getLocation())) {
            // Purpur skips ItemStack.useOn entirely if useInteractedBlock is denied.
            // Only pass through inert supports facing a legal placement. Never override
            // another listener's DENY. onPlace still checks the actual block(s).
            var item = event.getItem();
            if (item != null
                    && item.getType().isBlock()
                    && inertSupport(block)
                    && allowedAt(
                            event.getPlayer(),
                            block.getRelative(event.getBlockFace()).getLocation())) return;
            event.setUseItemInHand(Event.Result.DENY);
            if (!visitorMay(event.getPlayer(), block)) {
                event.setUseInteractedBlock(Event.Result.DENY);
            }
        }
    }

    /**
     * Blocks a visitor may still use inside a plot the owner opened them for (doors, switches,
     * music; never containers). Not outside plots and not where the visit policy excludes them.
     */
    private boolean visitorMay(Player player, Block block) {
        Optional<PlotState> s = store.stateAt(block.getLocation());
        if (s.isEmpty() || !PlotPresence.allowed(player, s.get())) {
            return false;
        }
        int flag = flagOf(block.getType());
        return flag != 0 && s.get().profile.visitorsMay(flag);
    }

    static int flagOf(Material m) {
        String n = m.name();
        if (m == Material.IRON_DOOR || m == Material.IRON_TRAPDOOR) {
            return 0;
        }
        if (n.endsWith("_DOOR") || n.endsWith("_TRAPDOOR") || n.endsWith("_FENCE_GATE")) {
            return PlotProfile.DOORS;
        }
        if (n.endsWith("_BUTTON") || m == Material.LEVER) {
            return PlotProfile.SWITCHES;
        }
        if (m == Material.NOTE_BLOCK
                || m == Material.JUKEBOX
                || n.endsWith("_BELL")
                || m == Material.BELL) {
            return PlotProfile.MUSIC;
        }
        return 0;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        if (!allowGrowth(
                event.getBlock().getLocation(), event.getPlayer(), event.getBlocks(), false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        if (!allowGrowth(event.getLocation(), event.getPlayer(), event.getBlocks(), true)) {
            event.setCancelled(true);
        }
    }

    private boolean allowGrowth(
            Location origin, @Nullable Player player, List<BlockState> changes, boolean structure) {
        if (!housing(origin.getWorld())) {
            return true;
        }
        Optional<PlotState> state = store.stateAt(origin);
        if (state.isEmpty()) {
            return false;
        }
        PlotInfo plot = state.get().info;
        // Dispensers and natural growth have no player, but still need a plot.
        if (player != null && !PlotAccess.can(player, plot, PlotPermission.BUILD)) {
            return false;
        }
        return constrainGrowth(
                changes,
                structure,
                block -> plot.contains(block.getWorld().getName(), block.getX(), block.getZ()));
    }

    // Trees must stay intact. For scattered vegetation only discard out-of-plot changes.
    static <T> boolean constrainGrowth(List<T> changes, boolean structure, Predicate<T> inside) {
        if (structure) {
            return changes.stream().allMatch(inside);
        }
        changes.removeIf(inside.negate());
        return !changes.isEmpty();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (housing(event.getBlock().getWorld())
                && !allowedAt(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketFillEvent event) {
        if (housing(event.getBlock().getWorld())
                && !allowedAt(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        Player player = event.getPlayer();
        Location at = event.getBlock().getLocation();
        if (player == null || !housing(at.getWorld())) {
            return;
        }
        if (!allowedAt(player, at) || overEntityLimit(at)) {
            event.setCancelled(true);
            kit.actionBar(
                    player,
                    "world.housing.entity_limit",
                    Placeholder.unparsed(
                            "limit", String.valueOf(kit.balance().housingEntityLimit())));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        Player player = event.getPlayer();
        Location at = event.getBlock().getLocation();
        if (player == null || !housing(at.getWorld())) {
            return;
        }
        if (!allowedAt(player, at) || overEntityLimit(at)) {
            event.setCancelled(true);
            kit.actionBar(
                    player,
                    "world.housing.entity_limit",
                    Placeholder.unparsed(
                            "limit", String.valueOf(kit.balance().housingEntityLimit())));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangBreak(HangingBreakByEntityEvent event) {
        Location at = WorldKit.loc(event.getEntity());
        if (!housing(at.getWorld())) {
            return;
        }
        if (!(event.getRemover() instanceof Player player) || !allowedAt(player, at)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        Entity target = event.getRightClicked();
        Location at = WorldKit.loc(target);
        if (!housing(at.getWorld()) || target instanceof Interaction) {
            return; // Personal aquarium and furniture clicks (Interaction) are handled by
            // Collection and decor
        }
        if (!allowedAt(event.getPlayer(), at)) {
            event.setCancelled(true);
        }
    }

    // The two events below extend PlayerInteractEntityEvent but have their own HandlerList, so they
    // do not reach the handler above
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteractAt(PlayerInteractAtEntityEvent event) {
        onEntityInteract(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        onEntityInteract(event);
    }

    /** Boats and minecarts arrive as vehicle events, not EntityDamageByEntityEvent. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        if (deniedVehicle(event.getVehicle(), event.getAttacker())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        if (deniedVehicle(event.getVehicle(), event.getAttacker())) {
            event.setCancelled(true);
        }
    }

    private boolean deniedVehicle(Entity vehicle, @Nullable Entity attacker) {
        Location at = WorldKit.loc(vehicle);
        if (!housing(at.getWorld())) {
            return false;
        }
        return !(attacker instanceof Player player) || !allowedAt(player, at);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        Location at = WorldKit.loc(event.getEntity());
        if (!housing(at.getWorld()) || event.getEntity() instanceof Player) {
            return;
        }
        if (!(event.getDamager() instanceof Player player) || !allowedAt(player, at)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        Location at = event.getLocation();
        if (!housing(at.getWorld())) {
            return;
        }
        switch (event.getSpawnReason()) {
            case CUSTOM, COMMAND, DEFAULT -> {
                // Plugin visuals (personal aquarium rigs etc.)
            }
            case SPAWNER_EGG -> {
                if (store.stateAt(at).isEmpty() || overEntityLimit(at)) {
                    event.setCancelled(true);
                }
            }
            default -> event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (housing(event.getBlock().getWorld())
                && crosses(
                        event.getBlock(),
                        event.getBlocks(),
                        event.getDirection().getModX(),
                        event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        if (housing(event.getBlock().getWorld())
                && crosses(
                        event.getBlock(),
                        event.getBlocks(),
                        event.getDirection().getModX(),
                        event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    private boolean crosses(Block piston, List<Block> blocks, int dx, int dz) {
        Optional<PlotState> home = store.stateAt(piston.getLocation());
        if (home.isEmpty()) {
            return true;
        }
        PlotInfo plot = home.get().info;
        for (Block b : blocks) {
            if (!plot.contains(plot.world(), b.getX() + 0.5, b.getZ() + 0.5)
                    || !plot.contains(plot.world(), b.getX() + dx + 0.5, b.getZ() + dz + 0.5)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        Block from = event.getBlock();
        if (!housing(from.getWorld())) {
            return;
        }
        Optional<PlotState> a = store.stateAt(from.getLocation());
        Optional<PlotState> b = store.stateAt(event.getToBlock().getLocation());
        if (a.isEmpty() || b.isEmpty() || a.get() != b.get()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (housing(event.getLocation().getWorld())) {
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        if (housing(event.getBlock().getWorld())) {
            event.blockList().clear();
        }
    }

    /**
     * Number of entities in the plot (excluding players, non-persistent entities and plugin decor).
     */
    private boolean overEntityLimit(Location at) {
        Optional<PlotState> s = store.stateAt(at);
        World world = at.getWorld();
        if (s.isEmpty() || world == null) {
            return true;
        }
        PlotInfo p = s.get().info;
        BoundingBox box =
                new BoundingBox(
                        p.minX(),
                        world.getMinHeight(),
                        p.minZ(),
                        p.maxX() + 1,
                        world.getMaxHeight(),
                        p.maxZ() + 1);
        int count = 0;
        for (Entity e : world.getNearbyEntities(box)) {
            if (e instanceof Player
                    || !e.isPersistent()
                    || e.getPersistentDataContainer().has(kit.key("decor"))) {
                continue;
            }
            count++;
        }
        return count >= kit.balance().housingEntityLimit();
    }
}
