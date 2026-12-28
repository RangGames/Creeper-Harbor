package wiki.creeper.harbor.world.housing;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotPermission;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.content.DecorDef;

/**
 * Purchases go directly to the dock bag. Only legacy and interrupted deliveries use SQL.
 *
 * <p>Placed block decor is recorded in the chunk PDC as position → decor ID. Placing tank decor
 * creates a personal aquarium slot (DisplayAnchor, housing_anchor) and notifies Collection via
 * DisplayAnchorChangedEvent. Furniture is ItemDisplay + Interaction (sneak + right-click to recover
 * it).
 */
public final class DecorManager implements Listener {

    private final WorldKit kit;
    private final HousingManager housing;
    private final Set<UUID> claiming = new HashSet<>();
    private final DecorShop shop;
    private final DecorCatalogue catalogue;
    private final DecorPlacement placement;
    private final DecorCrafting crafting;
    private final DecorCarry carry;

    public DecorManager(
            WorldKit kit,
            HousingManager housing,
            Payments payments,
            Function<UUID, CompletableFuture<Integer>> bestTier) {
        this.kit = kit;
        this.housing = housing;
        this.catalogue = new DecorCatalogue(kit);
        this.shop = new DecorShop(kit, payments, bestTier, this, catalogue);
        this.placement = new DecorPlacement(kit, housing, this);
        this.crafting = new DecorCrafting(kit, housing, this, placement);
        housing.builds().decor = this;
        this.carry = new DecorCarry(kit, this);
        housing.onPlotEntry(this::resume);
    }

    @EventHandler
    public void reloadCatalogue(wiki.creeper.harbor.core.api.event.ContentReloadedEvent event) {
        catalogue.publish();
    }

    public void start() {
        catalogue.start();
        Bukkit.getOnlinePlayers().forEach(this::load);
        var _ =
                kit.tasks()
                        .timer(
                                10,
                                10,
                                () -> {
                                    for (Player player : Bukkit.getOnlinePlayers()) {
                                        if (kit.api().players().frozen(player.getUniqueId())
                                                || player.isDead()) continue;
                                        boolean inside = housing.isHousingWorld(player.getWorld());
                                        if (inside != DockBag.active(player))
                                            switchBag(player, inside);
                                        if (inside) {
                                            DockBag.sort(player);
                                            if (player.getInventory().firstEmpty() >= 0)
                                                carry.transfer(player, true);
                                        }
                                    }
                                });
    }

    NamespacedKey tag() {
        return kit.key("decor");
    }

    Optional<DecorDef> def(HarborId id) {
        return kit.api().content().snapshot().get(DecorDef.TYPE, id);
    }

    /** A decor item as the shop hands it out (tagged, so it can be placed and returned). */
    ItemStack item(DecorDef d, int amount) {
        return shop.item(d, amount);
    }

    Optional<DecorDef> def(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        String raw = stack.getPersistentDataContainer().get(tag(), PersistentDataType.STRING);
        return raw == null ? Optional.empty() : HarborId.tryParse(raw).flatMap(this::def);
    }

    boolean isDecor(ItemStack stack) {
        return DockTool.matches(stack) || def(stack).isPresent() || crafting.marked(stack);
    }

    boolean canBuild(Player player) {
        return player.isOnline()
                && !player.isDead()
                && !kit.api().players().frozen(player.getUniqueId())
                && housing.isHousingWorld(player.getWorld())
                && housing.stateAt(WorldKit.loc(player))
                        .filter(plot -> housing.can(player, plot.info, PlotPermission.BUILD))
                        .isPresent();
    }

    private void resume(Player player) {
        if (canBuild(player)) {
            switchBag(player, true);
            carry.transfer(player, true);
            DockTool.upgrade(player);
        }
    }

    /** Drain legacy balances in bounded batches. Unknown items remain untouched. */
    private void load(Player player) {
        UUID uuid = player.getUniqueId();
        if (!player.isOnline()
                || player.isDead()
                || kit.api().players().frozen(uuid)
                || !claiming.add(uuid)) return;
        var task =
                kit.api()
                        .database()
                        .async(c -> HousingRepository.decor(c, uuid))
                        .thenComposeAsync(
                                counts -> {
                                    if (!player.isOnline()
                                            || player.isDead()
                                            || kit.api().players().frozen(uuid))
                                        return CompletableFuture.<Void>completedFuture(null);
                                    Map<HarborId, Integer> amounts =
                                            new java.util.TreeMap<>(
                                                    java.util.Comparator.comparing(
                                                            HarborId::toString));
                                    Map<HarborId, ItemStack> stacks =
                                            new java.util.LinkedHashMap<>();
                                    for (var entry : counts.entrySet()) {
                                        var d = def(entry.getKey()).orElse(null);
                                        if (d == null) continue;
                                        var stack = item(d, 1);
                                        int amount =
                                                Math.min(entry.getValue(), stack.getMaxStackSize());
                                        stack.setAmount(amount);
                                        if (!DockBag.fits(player, stack)) continue;
                                        amounts.put(entry.getKey(), amount);
                                        stacks.put(entry.getKey(), stack);
                                        if (stacks.size() == 36) break;
                                    }
                                    if (stacks.isEmpty()) {
                                        if (!counts.isEmpty()) retry(player);
                                        return CompletableFuture.<Void>completedFuture(null);
                                    }
                                    return kit.api()
                                            .database()
                                            .asyncVoid(
                                                    c -> {
                                                        for (var entry : amounts.entrySet())
                                                            HousingRepository.takeDecor(
                                                                    c,
                                                                    uuid,
                                                                    entry.getKey(),
                                                                    entry.getValue());
                                                    })
                                            .thenComposeAsync(
                                                    _ -> {
                                                        if (!player.isOnline()
                                                                || player.isDead()
                                                                || kit.api()
                                                                        .players()
                                                                        .frozen(uuid)) {
                                                            return kit.api()
                                                                    .database()
                                                                    .asyncVoid(
                                                                            c -> {
                                                                                for (var entry :
                                                                                        amounts
                                                                                                .entrySet())
                                                                                    HousingRepository
                                                                                            .addDecor(
                                                                                                    c,
                                                                                                    uuid,
                                                                                                    entry
                                                                                                            .getKey(),
                                                                                                    entry
                                                                                                            .getValue());
                                                                            });
                                                        }
                                                        for (var stack : stacks.values())
                                                            wiki.creeper.harbor.core.api
                                                                    .DockDelivery.give(
                                                                    kit.api(), player, stack);
                                                        if (!amounts.equals(counts)) retry(player);
                                                        return CompletableFuture
                                                                .<Void>completedFuture(null);
                                                    },
                                                    kit.tasks().main());
                                },
                                kit.tasks().main());
        kit.api().players().holdSession(uuid, task);
        var _ =
                task.whenCompleteAsync(
                        (_, error) -> {
                            claiming.remove(uuid);
                            if (error != null) {
                                kit.log().error("Dock recovery failed: {}", uuid, error);
                                retry(player);
                            }
                        },
                        kit.tasks().main());
    }

    private void retry(Player player) {
        var _ = kit.tasks().later(100, () -> load(player));
    }

    @EventHandler
    public void respawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        var _ = kit.tasks().later(1, () -> load(event.getPlayer()));
    }

    private void recover(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) retry(p);
    }

    void addCount(UUID uuid, HarborId decor, int amount) {
        var _ =
                kit.api()
                        .database()
                        .asyncVoid(c -> HousingRepository.addDecor(c, uuid, decor, amount))
                        .thenRunAsync(() -> recover(uuid), kit.tasks().main());
    }

    /** Recovered decor waiting for the world save (owner → decor → count). Main thread only. */
    private final Map<UUID, Map<HarborId, Integer>> unsavedCredits = new HashMap<>();

    private final Set<UUID> worldSavePending = new HashSet<>();

    /** Offline returns become recoverable only after the removal is saved. */
    void creditAfterWorldSave(World world, UUID owner, HarborId decor, int amount) {
        unsavedCredits
                .computeIfAbsent(owner, u -> new HashMap<>())
                .merge(decor, amount, Integer::sum);
        scheduleWorldSave(world);
    }

    /** Preserve actual items (including crafted metadata) even if the bag filled up. */
    void give(Player player, ItemStack item, World world) {
        var leftovers = player.getInventory().addItem(item);
        if (!leftovers.isEmpty()) {
            DockBag.defer(
                    player.getPersistentDataContainer(), java.util.List.copyOf(leftovers.values()));
            kit.actionBar(player, "world.decor.inventory_full");
        }
        kit.api().players().saveSoon(player.getUniqueId());
        scheduleWorldSave(world);
    }

    private void scheduleWorldSave(World world) {
        UUID worldId = world.getUID();
        if (!worldSavePending.add(worldId)) {
            return;
        }
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    worldSavePending.remove(worldId);
                                    World w = Bukkit.getWorld(worldId);
                                    if (w != null) {
                                        w.save();
                                    }
                                    flushCredits(false);
                                });
    }

    /**
     * Writes the pending recovered decor to the DB after the world save (or at shutdown: worlds are
     * saved after plugins are disabled).
     */
    public void flushCredits(boolean blocking) {
        if (unsavedCredits.isEmpty()) {
            return;
        }
        Map<UUID, Map<HarborId, Integer>> batch = new HashMap<>(unsavedCredits);
        unsavedCredits.clear();
        SqlConsumer write =
                c -> {
                    for (var owner : batch.entrySet()) {
                        for (var e : owner.getValue().entrySet()) {
                            HousingRepository.addDecor(c, owner.getKey(), e.getKey(), e.getValue());
                        }
                    }
                };
        if (!blocking) {
            var _ =
                    kit.api()
                            .database()
                            .asyncVoid(write)
                            .thenRunAsync(
                                    () -> batch.keySet().forEach(this::recover),
                                    kit.tasks().main());
            return;
        }
        // Shutting down: the DB connection closes soon, so write and wait
        try {
            kit.api().database().txVoid(write);
        } catch (java.sql.SQLException e) {
            kit.log().error("장식 회수분 저장 실패 (종료 중): {}", batch, e);
        }
    }

    /** Placement/removal listener; register it alongside this manager. */
    public DecorPlacement placement() {
        return placement;
    }

    /** Read-only catalogue and recipe round trip for the server console. */
    public String checkMaterials() {
        return new DockCheck(kit, this, crafting).run();
    }

    public void trial() {
        DockTrial.start(kit);
    }

    ItemStack preview(DecorDef def) {
        return shop.preview(def, java.util.List.of());
    }

    void harvest(org.bukkit.event.block.BlockBreakEvent event, org.bukkit.block.Block block) {
        crafting.harvest(event, block, Map.of());
    }

    public Listener crafting() {
        return crafting;
    }

    // ------------------------------------------------------------------ shop

    public void buildingTool(Player player) {
        if (!DockBag.active(player) || !canBuild(player)) {
            player.sendMessage("건축 권한이 있는 부두에서만 도구를 받을 수 있어요.");
            return;
        }
        DockTool.choose(
                player,
                housing.builds(),
                choice -> {
                    // The player may have changed plots or started a handoff with the dialog open.
                    if (DockBag.active(player)
                            && canBuild(player)
                            && (choice != DockTool.Mode.INSTANT
                                    || housing.builds().allowInstant(player))
                            && DockTool.issue(player, choice)) {
                        kit.api().players().saveSoon(player.getUniqueId());
                    }
                });
    }

    // Keep the utility out of containers, crafting grids and frames. Normal inventory moves are
    // fine.
    @EventHandler(ignoreCancelled = true)
    public void onToolClick(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player player)) return;
        if (e.isShiftClick()
                && DockTool.matches(e.getCurrentItem())
                && e.getView().getTopInventory().getType()
                        != org.bukkit.event.inventory.InventoryType.CRAFTING) {
            e.setCancelled(true);
            return;
        }
        if (e.getRawSlot() < 0 || e.getRawSlot() >= e.getView().getTopInventory().getSize()) return;
        int key = e.getHotbarButton();
        if (DockTool.matches(e.getCursor())
                || (key >= 0 && DockTool.matches(player.getInventory().getItem(key)))
                || (e.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND
                        && DockTool.matches(player.getInventory().getItemInOffHand())))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onToolDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (DockTool.matches(e.getOldCursor())
                && e.getRawSlots().stream()
                        .anyMatch(slot -> slot < e.getView().getTopInventory().getSize()))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onToolFrame(org.bukkit.event.player.PlayerInteractEntityEvent e) {
        if ((e.getRightClicked() instanceof org.bukkit.entity.ItemFrame
                        || e.getRightClicked() instanceof org.bukkit.entity.ArmorStand)
                && DockTool.matches(e.getPlayer().getInventory().getItem(e.getHand())))
            e.setCancelled(true);
    }

    /** Decor shop (/부두 상점). */
    public void openShop(Player player) {
        shop.openShop(player);
    }

    public void openSouvenirs(Player player, java.util.function.BooleanSupplier active) {
        shop.openShop(player, true, active);
    }

    // ------------------------------------------------------------------ leaving the housing world

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        load(player);
        switchBag(player, housing.isHousingWorld(player.getWorld()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorld(PlayerChangedWorldEvent event) {
        switchBag(event.getPlayer(), housing.isHousingWorld(event.getPlayer().getWorld()));
    }

    private void switchBag(Player player, boolean inside) {
        if (inside == DockBag.active(player) || kit.api().players().frozen(player.getUniqueId()))
            return;
        DockBag.protectWindow(player);
        player.closeInventory();
        if (inside) carry.transfer(player, false);
        DockBag.switchTo(player, inside);
        if (inside) {
            carry.transfer(player, true);
            DockTool.upgrade(player);
        }
        kit.api().players().saveSoon(player.getUniqueId());
        player.sendActionBar(
                net.kyori.adventure.text.Component.text(
                        inside ? "부두 전용 가방 · /부두 상점" : "일반 가방으로 돌아왔습니다."));
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnder(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player
                && DockBag.active(player)
                && event.getInventory().getType()
                        == org.bukkit.event.inventory.InventoryType.ENDER_CHEST)
            event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent event) {
        if (DockBag.active(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && DockBag.active(p)) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        if (!DockBag.active(event.getEntity())) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
    }
}
