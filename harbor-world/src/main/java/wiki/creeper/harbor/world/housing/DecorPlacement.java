package wiki.creeper.harbor.world.housing;

import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.event.FurnitureRemoveEvent;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.content.DecorDef;

/**
 * Placing and removing decor in the world: block decor (chunk PDC), tanks (display anchors) and
 * furniture (split out of {@link DecorManager}).
 */
public final class DecorPlacement implements Listener {

    private final WorldKit kit;
    private final HousingManager housing;
    private final DecorManager decor;
    private final Tanks tanks;

    DecorPlacement(WorldKit kit, HousingManager housing, DecorManager decor) {
        this.kit = kit;
        this.housing = housing;
        this.decor = decor;
        this.tanks = new Tanks(kit, housing, this);
        housing.useTanks(tanks);
    }

    private NamespacedKey tag() {
        return decor.tag();
    }

    private Optional<DecorDef> def(HarborId id) {
        return decor.def(id);
    }

    private Optional<DecorDef> def(@Nullable ItemStack stack) {
        return decor.def(stack);
    }

    private void addCount(UUID uuid, HarborId id, int amount) {
        decor.addCount(uuid, id, amount);
    }

    private void creditAfterWorldSave(World world, UUID owner, HarborId id, int amount) {
        decor.creditAfterWorldSave(world, owner, id, amount);
    }

    /**
     * Core furniture inside a plot: allows removal if the player has build permission on the plot.
     * Furniture bought as decor goes into the owner's inventory when the owner removes it,
     * otherwise back to the owner's storage count (never the remover's).
     */
    @EventHandler(ignoreCancelled = true)
    public void onFurnitureRemove(FurnitureRemoveEvent event) {
        Optional<HousingManager.PlotState> plot = housing.stateAt(event.location());
        if (plot.isEmpty()) {
            return;
        }
        event.setAllowed(
                housing.can(event.player(), plot.get().info, PlotPermission.BUILD)
                        && housing.builds()
                                .extra(event.player(), event.location().getBlock(), false));
        Optional<DecorDef> d = def(event.item());
        if (d.isEmpty() || !event.allowed()) {
            return;
        }
        event.setReturnItem(false);
        World world = event.location().getWorld();
        Player remover = event.player();
        if (world != null && plot.get().info.canBuild(remover.getUniqueId())) {
            decor.give(remover, event.item().clone(), world);
        } else if (world != null) {
            creditAfterWorldSave(world, plot.get().info.owner(), d.get().id(), 1);
        } else {
            addCount(plot.get().info.owner(), d.get().id(), 1);
        }
    }

    NamespacedKey blockKey(Block block) {
        return kit.key("d_" + (block.getX() & 15) + "_" + block.getY() + "_" + (block.getZ() & 15));
    }

    Optional<DecorDef> placedAt(Block block) {
        String raw =
                block.getChunk()
                        .getPersistentDataContainer()
                        .get(blockKey(block), PersistentDataType.STRING);
        return raw == null ? Optional.empty() : HarborId.tryParse(raw).flatMap(this::def);
    }

    boolean tagged(Block block) {
        return block.getChunk().getPersistentDataContainer().has(blockKey(block));
    }

    void tag(Block block, DecorDef d) {
        block.getChunk()
                .getPersistentDataContainer()
                .set(blockKey(block), PersistentDataType.STRING, d.id().toString());
    }

    void untag(Block block) {
        block.getChunk().getPersistentDataContainer().remove(blockKey(block));
    }

    /**
     * Whether the block there is still that decor (if a piston or liquid changed it, only the tag
     * is left).
     */
    private boolean matches(Block block, DecorDef d) {
        HarborId custom = d.block();
        if (custom != null) {
            return kit.api().furniture().blockAt(block).map(custom::equals).orElse(false);
        }
        if (d.kind() == DecorDef.Kind.TANK) {
            // Tank blocks cannot be pushed or washed away, and tanks placed before their material
            // changed (glass → barrier) must still return their decor
            return !block.getType().isAir();
        }
        String raw = d.material();
        Material m = raw == null ? null : Material.matchMaterial(raw);
        // Blocks whose type changes when placed (like wall torches) are compared by their placement
        // item
        return m != null
                && (block.getType() == m || block.getBlockData().getPlacementMaterial() == m);
    }

    /**
     * Clears a leftover tag where something other than decor was placed (and the aquarium slot for
     * a tank).
     */
    private void clearStale(Block block) {
        Optional<DecorDef> d = placedAt(block);
        if (d.isPresent() && d.get().kind() == DecorDef.Kind.TANK) {
            tanks.remove(block, housing.stateAt(block.getLocation()), d.get());
        }
        block.getChunk().getPersistentDataContainer().remove(blockKey(block));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!housing.isHousingWorld(event.getBlockPlaced().getWorld())) {
            if (decor.isDecor(event.getItemInHand())) event.setCancelled(true);
            return;
        }
        Optional<DecorDef> d = def(event.getItemInHand());
        Block block = DockMaterials.anchor(event.getBlockPlaced());
        if (d.isEmpty()) {
            if (tagged(block)) {
                clearStale(block);
            }
            return;
        }
        Optional<HousingManager.PlotState> plot = housing.stateAt(block.getLocation());
        if (plot.isEmpty()
                || (d.get().kind() == DecorDef.Kind.FURNITURE && d.get().furniture() == null)) {
            event.setCancelled(true);
            return;
        }
        if (d.get().kind() == DecorDef.Kind.FURNITURE) {
            return; // Core furniture placement confirmation (no block is placed)
        }
        if (d.get().kind() == DecorDef.Kind.TANK) {
            if (!tanks.place(event.getPlayer(), plot.get(), d.get(), block)) {
                event.setCancelled(true);
            }
            return;
        }
        tag(block, d.get());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!housing.isHousingWorld(event.getBlock().getWorld())
                || DockMaterials.furnitureCheck(kit, event)) return;
        if (event.isDropItems()) {
            // A lantern loses support before it can produce its own player break event.
            recoverLantern(event, BlockFace.UP);
            recoverLantern(event, BlockFace.DOWN);
        }
        Block block = DockMaterials.anchor(event.getBlock());
        Optional<DecorDef> d = placedAt(block);
        if (d.isEmpty()) {
            // Crafted placements have their own listener. Never pay again for their base block.
            if (!tagged(block)) recoverTerrain(event, block);
            return;
        }
        if (!matches(block, d.get())) {
            clearStale(block);
            // Dirt can turn into grass, logs can be stripped and coral can die.
            recoverTerrain(event, block);
            return;
        }
        block.getChunk().getPersistentDataContainer().remove(blockKey(block));
        if (d.get().kind() == DecorDef.Kind.BLOCK
                && d.get().block() == null
                && event.getPlayer().getGameMode() == GameMode.SURVIVAL) {
            decor.harvest(event, block);
            return;
        }
        event.setDropItems(false);
        Optional<HousingManager.PlotState> plot = housing.stateAt(block.getLocation());
        Player breaker = event.getPlayer();
        UUID owner =
                plot.map(p -> p.info.recoveryOwner(breaker.getUniqueId()))
                        .orElse(breaker.getUniqueId());
        if (owner.equals(breaker.getUniqueId())) {
            // The owner gets the decor item straight into their inventory, in any game mode
            // (proposed); it goes back to storage when leaving the housing world. Anyone else
            // breaking it returns it to the owner's storage
            decor.give(breaker, decor.item(d.get(), DockMaterials.units(block)), block.getWorld());
        } else {
            creditAfterWorldSave(block.getWorld(), owner, d.get().id(), DockMaterials.units(block));
        }
        if (d.get().kind() == DecorDef.Kind.TANK) {
            tanks.remove(block, plot, d.get());
        }
    }

    private void recoverLantern(BlockBreakEvent event, BlockFace side) {
        Block support = event.getBlock();
        int y = support.getY() + side.getModY();
        if (y < support.getWorld().getMinHeight() || y >= support.getWorld().getMaxHeight()) return;
        Block lamp = support.getRelative(side);
        if (lamp.getType() != Material.LANTERN && lamp.getType() != Material.SOUL_LANTERN) return;
        if (!(lamp.getBlockData() instanceof org.bukkit.block.data.type.Lantern data)
                || data.isHanging() != (side == BlockFace.DOWN)) return;
        var player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL
                || !wiki.creeper.harbor.core.api.DockBag.active(player)
                || kit.api().players().frozen(player.getUniqueId())) return;
        var state = housing.stateAt(lamp.getLocation()).orElse(null);
        if (state == null || !PlotAccess.canModify(player, state)) return;
        var stock = DockMaterials.lookup(kit, lamp.getType()).orElse(null);
        if (stock == null || (tagged(lamp) && !placedAt(lamp).filter(stock::equals).isPresent()))
            return;
        // Remove the block without vanilla drops; waterlogged lanterns leave their water behind.
        var item = decor.item(stock, 1);
        lamp.setType(data.isWaterlogged() ? Material.WATER : Material.AIR, false);
        untag(lamp);
        decor.give(player, item, lamp.getWorld());
    }

    private void recoverTerrain(BlockBreakEvent event, Block block) {
        Player player = event.getPlayer();
        if (!event.isDropItems()
                || player.getGameMode() != GameMode.SURVIVAL
                || !wiki.creeper.harbor.core.api.DockBag.active(player)
                || kit.api().players().frozen(player.getUniqueId())) return;
        var state = housing.stateAt(block.getLocation()).orElse(null);
        if (state == null || !PlotAccess.canModify(player, state)) return;
        var stock = DockMaterials.lookup(kit, block.getType()).orElse(null);
        if (stock == null) return;
        decor.harvest(event, block);
    }

    // Natural decay must not leave apples, sticks or saplings that the dock bag cannot pick up.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDecay(org.bukkit.event.block.LeavesDecayEvent event) {
        Block block = event.getBlock();
        if (!housing.isHousingWorld(block.getWorld())
                || !(block.getBlockData() instanceof org.bukkit.block.data.type.Leaves leaves))
            return;
        event.setCancelled(true);
        if (tagged(block)) {
            leaves.setPersistent(true);
            block.setBlockData(leaves, false);
        } else {
            block.setType(leaves.isWaterlogged() ? Material.WATER : Material.AIR, false);
        }
    }

    // A falling entity would leave the recorded position and become an untagged item.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(org.bukkit.event.entity.EntityChangeBlockEvent event) {
        var b = event.getBlock();
        if (event.getEntity() instanceof org.bukkit.entity.FallingBlock
                && housing.isHousingWorld(b.getWorld())
                && tagged(b)) event.setCancelled(true);
    }

    /**
     * Left-click on a tank block that cannot be mined (material: minecraft:barrier, so only the
     * tank model shows and multi-block tanks have no glass seams): break it as the player right
     * away, so the usual break handling (plot permission, decor return) runs. Creative players
     * break barriers themselves.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onHitTank(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Player player = event.getPlayer();
        if (event.getAction() != Action.LEFT_CLICK_BLOCK
                || block == null
                || block.getType() != Material.BARRIER
                || player.getGameMode() == GameMode.CREATIVE
                || placedAt(block).map(d -> d.kind() != DecorDef.Kind.TANK).orElse(true)) {
            return;
        }
        event.setCancelled(true);
        var _ = player.breakBlock(block);
    }

    // Decor tags are tied to positions, so moving the block leaves only the tag behind: prevent
    // decor
    // blocks from being pushed, pulled or washed away by liquids
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (!housing.isHousingWorld(event.getBlock().getWorld())) {
            return;
        }
        BlockFace dir = event.getDirection();
        if (tagged(event.getBlock().getRelative(dir))) {
            event.setCancelled(true); // Breakable decor in the piston head's spot (torches etc.)
            return;
        }
        for (Block b : event.getBlocks()) {
            if (tagged(b) || tagged(b.getRelative(dir))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(BlockPistonRetractEvent event) {
        if (!housing.isHousingWorld(event.getBlock().getWorld())) {
            return;
        }
        for (Block b : event.getBlocks()) {
            if (tagged(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        Block to = event.getToBlock();
        if (housing.isHousingWorld(to.getWorld()) && tagged(to)) {
            event.setCancelled(true);
        }
    }

    /** Furniture placement: right-click a block inside a plot while holding furniture decor. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack hand = player.getInventory().getItemInMainHand();
        Optional<DecorDef> d = def(hand);
        Block clicked = event.getClickedBlock();
        if (d.isEmpty()
                || d.get().kind() != DecorDef.Kind.FURNITURE
                || d.get().furniture() != null
                || clicked == null) {
            return; // Core furniture (furniture:) is placed by Core
        }
        event.setCancelled(true);
        Block target = clicked.getRelative(event.getBlockFace());
        Optional<HousingManager.PlotState> plot = housing.stateAt(target.getLocation());
        if (plot.isEmpty()
                || !housing.can(player, plot.get().info, PlotPermission.BUILD)
                || !housing.builds().extra(player, target, true)
                || !target.getType().isAir()) {
            kit.actionBar(player, "world.housing.no_build");
            return;
        }
        World world = target.getWorld();
        Location at = target.getLocation().add(0.5, 0, 0.5);
        at.setYaw(Math.round(WorldKit.loc(player).getYaw() / 90f) * 90f + 180f);
        String model = d.get().model();
        ItemStack look = ItemStack.of(Material.PAPER);
        ItemModels.apply(look, model);
        String decorId = d.get().id().toString();
        ItemDisplay display =
                world.spawn(
                        at.clone().add(0, 0.5, 0),
                        ItemDisplay.class,
                        e -> {
                            e.setItemStack(look);
                            e.setPersistent(true);
                            e.getPersistentDataContainer()
                                    .set(tag(), PersistentDataType.STRING, decorId);
                        });
        world.spawn(
                at,
                Interaction.class,
                e -> {
                    e.setInteractionWidth(0.9f);
                    e.setInteractionHeight(1.0f);
                    e.setPersistent(true);
                    e.getPersistentDataContainer().set(tag(), PersistentDataType.STRING, decorId);
                    e.getPersistentDataContainer()
                            .set(
                                    kit.key("decor_display"),
                                    PersistentDataType.STRING,
                                    display.getUniqueId().toString());
                });
        hand.setAmount(hand.getAmount() - 1);
    }

    /** Furniture recovery: sneak + right-click (build permission). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onFurniture(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Interaction box)) {
            return;
        }
        String decorId = box.getPersistentDataContainer().get(tag(), PersistentDataType.STRING);
        if (decorId == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        Optional<HousingManager.PlotState> plot = housing.stateAt(WorldKit.loc(box));
        if (!player.isSneaking()
                || plot.isEmpty()
                || !housing.can(player, plot.get().info, PlotPermission.BUILD)
                || !housing.builds().extra(player, WorldKit.loc(box).getBlock(), false)) {
            return;
        }
        String displayId =
                box.getPersistentDataContainer()
                        .get(kit.key("decor_display"), PersistentDataType.STRING);
        if (displayId != null) {
            try {
                Entity display = Bukkit.getEntity(UUID.fromString(displayId));
                if (display != null) {
                    display.remove();
                }
            } catch (IllegalArgumentException e) {
                // Ignore an invalid UUID
            }
        }
        World world = box.getWorld();
        box.remove();
        HarborId.tryParse(decorId)
                .ifPresent(
                        id -> {
                            UUID owner = plot.get().info.recoveryOwner(player.getUniqueId());
                            var definition = decor.def(id).orElse(null);
                            if (owner.equals(player.getUniqueId()) && definition != null)
                                decor.give(player, decor.item(definition, 1), world);
                            else creditAfterWorldSave(world, owner, id, 1);
                        });
        kit.actionBar(player, "world.decor.furniture_removed");
    }
}
