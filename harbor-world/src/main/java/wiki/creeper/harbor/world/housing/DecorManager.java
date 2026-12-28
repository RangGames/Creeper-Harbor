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
import org.bukkit.event.player.PlayerQuitEvent;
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
 * Housing decor (docs 20 8.4 'decor shop' · 'personal aquarium'). Buying from the decor shop
 * (housing_decor.yml) updates the ledger (HOUSING_DECOR) and the owned count (housing_decor_owned)
 * in one transaction (ShopService.charge if Economy is present). Bought decor accumulates as a
 * count rather than inventory items and is taken out from the palette inside a plot to place it.
 * Breaking it drops the item for the plot owner (others return it to the owner's count), and
 * leaving the housing world packs carried decor into the synced player snapshot.
 *
 * <p>Placed block decor is recorded in the chunk PDC as position → decor ID. Placing tank decor
 * creates a personal aquarium slot (DisplayAnchor, housing_anchor) and notifies Collection via
 * DisplayAnchorChangedEvent. Furniture is ItemDisplay + Interaction (sneak + right-click to recover
 * it).
 */
public final class DecorManager implements Listener {

    private final WorldKit kit;
    private final HousingManager housing;
    private final Map<UUID, Map<HarborId, Integer>> owned = new HashMap<>();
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
                                        if (inside) DockBag.sort(player);
                                    }
                                });
    }

    NamespacedKey tag() {
        return kit.key("decor");
    }

    Optional<DecorDef> def(HarborId id) {
        return kit.api().content().snapshot().get(DecorDef.TYPE, id);
    }

    /** A decor item as the palette hands it out (tagged, so it can be placed and returned). */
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

    public int count(UUID player, HarborId decor) {
        return owned.getOrDefault(player, Map.of()).getOrDefault(decor, 0);
    }

    private void load(Player player) {
        UUID uuid = player.getUniqueId();
        var _ =
                kit.api()
                        .database()
                        .async(c -> HousingRepository.decor(c, uuid))
                        .thenAcceptAsync(
                                map -> {
                                    if (player.isOnline()) owned.put(uuid, new HashMap<>(map));
                                },
                                kit.tasks().main());
    }

    void addCount(UUID uuid, HarborId decor, int amount) {
        owned.computeIfAbsent(uuid, u -> new HashMap<>()).merge(decor, amount, Integer::sum);
        var _ =
                kit.api()
                        .database()
                        .asyncVoid(c -> HousingRepository.addDecor(c, uuid, decor, amount));
    }

    /** Recovered decor waiting for the world save (owner → decor → count). Main thread only. */
    private final Map<UUID, Map<HarborId, Integer>> unsavedCredits = new HashMap<>();

    private final Set<UUID> worldSavePending = new HashSet<>();

    /**
     * Returns decor removed from the world (blocks, furniture entities) to storage. The removal is
     * saved with the chunk, so writing the count to the DB right away would, if the server died
     * before the chunk was saved, leave the decor both revived in the world and in storage. The
     * in-memory count goes up at once, and the DB is written on the next tick after saving that
     * world (at most one save per tick however many are removed, proposed). The housing world only
     * has chunks near plots loaded, so the save is cheap.
     */
    void creditAfterWorldSave(World world, UUID owner, HarborId decor, int amount) {
        owned.computeIfAbsent(owner, u -> new HashMap<>()).merge(decor, amount, Integer::sum);
        unsavedCredits
                .computeIfAbsent(owner, u -> new HashMap<>())
                .merge(decor, amount, Integer::sum);
        scheduleWorldSave(world);
    }

    /**
     * Puts recovered decor straight into the player's inventory; what does not fit goes to their
     * storage (crafted items wait for a free dock slot). The world is saved on the next tick,
     * before the inventory's write-behind save, so a crash in between can lose the item but never
     * leave it both in the world and the inventory.
     */
    void give(Player player, ItemStack item, World world) {
        UUID uuid = player.getUniqueId();
        boolean stored = false;
        for (ItemStack rest : player.getInventory().addItem(item).values()) {
            Optional<DecorDef> d = def(rest);
            if (d.isPresent()) {
                creditAfterWorldSave(world, uuid, d.get().id(), rest.getAmount());
                stored = true;
                continue;
            }
            // Keep the actual crafted output, even for recipes costing fractions of a block.
            DockBag.defer(player.getPersistentDataContainer(), java.util.List.of(rest));
            kit.actionBar(player, "world.decor.craft_pending");
        }
        kit.api().players().saveSoon(uuid);
        if (stored) {
            kit.actionBar(player, "world.decor.inventory_full");
        }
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
            var _ = kit.api().database().asyncVoid(write);
            return;
        }
        // Shutting down: the DB connection closes soon, so write and wait
        try {
            kit.api().database().txVoid(write);
        } catch (java.sql.SQLException e) {
            kit.log().error("장식 회수분 저장 실패 (종료 중): {}", batch, e);
        }
    }

    /** Adjusts the in-memory owned count only (the caller writes the DB). Main thread only. */
    void adjustOwned(UUID uuid, HarborId decor, int delta) {
        owned.computeIfAbsent(uuid, u -> new HashMap<>()).merge(decor, delta, Integer::sum);
    }

    /** In-memory owned counts of a player (decor → count). Main thread only. */
    Map<HarborId, Integer> ownedOf(UUID uuid) {
        return owned.getOrDefault(uuid, Map.of());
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
                choice -> {
                    // The player may have changed plots or started a handoff with the dialog open.
                    if (DockBag.active(player)
                            && canBuild(player)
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

    // ------------------------------------------------------------------ palette

    /**
     * Decor palette (/부두 장식): only inside a plot the player may build in. Click for 1, shift-click
     * for 16.
     */
    public void openPalette(Player player) {
        resume(player);
        shop.openPalette(player);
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
                        inside ? "부두 전용 가방 · /부두 장식" : "일반 가방으로 돌아왔습니다."));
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

    // Leave both bags untouched during handoff, quit or cancellation. Core saves them together.
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        owned.remove(event.getPlayer().getUniqueId());
    }

    void deposit(Player player, boolean includeCrafted) {
        ItemStack[] contents = player.getInventory().getContents();
        Map<HarborId, Integer> totals =
                new java.util.TreeMap<>(java.util.Comparator.comparing(HarborId::toString));
        boolean moved = false;
        Map<HarborId, Double> crafted = new HashMap<>();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack == null) {
                continue;
            }
            Optional<DecorDef> d = def(stack);
            if (d.isPresent()) {
                totals.merge(d.get().id(), stack.getAmount(), Integer::sum);
                player.getInventory().setItem(i, null);
                moved = true;
                continue;
            }
            if (!includeCrafted) continue;
            Map<HarborId, Double> share = crafting.share(stack);
            if (!share.isEmpty()) {
                int amount = stack.getAmount();
                share.forEach((id, v) -> crafted.merge(id, v * amount, Double::sum));
                player.getInventory().setItem(i, null);
                moved = true;
            }
        }
        crafted.forEach(
                (id, v) -> {
                    int n = DecorCrafting.whole(v);
                    if (n > 0) {
                        totals.merge(id, n, Integer::sum);
                    }
                });
        if (moved) {
            returnToPalette(player.getUniqueId(), totals);
            kit.api().players().saveSoon(player.getUniqueId());
        }
    }

    /** Batch a return in one transaction, just like a multi-stack withdrawal. */
    void returnToPalette(UUID uuid, Map<HarborId, Integer> totals) {
        totals.forEach((id, n) -> adjustOwned(uuid, id, n));
        var _ =
                kit.api()
                        .database()
                        .asyncVoid(
                                c -> {
                                    for (var entry : totals.entrySet()) {
                                        HousingRepository.addDecor(
                                                c, uuid, entry.getKey(), entry.getValue());
                                    }
                                })
                        .whenCompleteAsync(
                                (v, error) -> {
                                    if (error == null) return;
                                    kit.log().error("장식 보관 실패: {} {}", uuid, totals, error);
                                    Player player = Bukkit.getPlayer(uuid);
                                    if (player != null && canBuild(player)) {
                                        totals.forEach(
                                                (id, n) -> {
                                                    adjustOwned(uuid, id, -n);
                                                    def(id).ifPresent(
                                                                    d -> {
                                                                        int left = n;
                                                                        while (left > 0) {
                                                                            ItemStack stack =
                                                                                    item(d, 1);
                                                                            int amount =
                                                                                    Math.min(
                                                                                            left,
                                                                                            stack
                                                                                                    .getMaxStackSize());
                                                                            stack.setAmount(amount);
                                                                            give(
                                                                                    player,
                                                                                    stack,
                                                                                    player
                                                                                            .getWorld());
                                                                            left -= amount;
                                                                        }
                                                                    });
                                                });
                                        kit.api().players().saveSoon(uuid);
                                    }
                                },
                                kit.tasks().main());
    }
}
