package wiki.creeper.harbor.world.housing;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataContainer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.core.api.FurnitureService;
import wiki.creeper.harbor.core.api.event.FurnitureRemoveEvent;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.region.ServerRouter;

/** Fixed console integration trial. No login, live plot, global player events or account writes. */
final class DockTrial {
    private DockTrial() {}

    private static boolean running;

    static void start(WorldKit kit) {
        var world = kit.bukkitWorld(kit.balance().housingWorld());
        int cell = kit.balance().housingCell();
        if (running
                || world == null
                || !HousingWorld.hostedHere(kit)
                || (cell - kit.balance().housingLargeSize()) / 2 < 16
                || (cell - kit.balance().housingBaseSize()) / 2 < 16) {
            kit.log().warn("Dock trial unavailable");
            return;
        }
        running = true;
        var _ =
                world.getChunkAtAsync(0, 0, false)
                        .whenCompleteAsync(
                                (chunk, error) -> {
                                    try {
                                        if (error != null || chunk == null || !chunk.isLoaded())
                                            throw new IllegalStateException(
                                                    "Trial chunk unavailable", error);
                                        run(kit, world.getBlockAt(8, world.getMaxHeight() - 8, 8));
                                        kit.log()
                                                .info(
                                                        "Dock trial PASS tool=1 visitorDenied=true fast=wood,stone,glass,dirt logs=4 planks=6 table=1 stairs=4 leafDrops=0 chair=1 lanterns=2 bagReload=1 cleaned=true");
                                    } catch (Exception | LinkageError failure) {
                                        kit.log().error("Dock trial FAIL", failure);
                                    } finally {
                                        running = false;
                                    }
                                },
                                kit.tasks().main());
    }

    private static void check(boolean pass, String reason) {
        if (!pass) throw new IllegalStateException(reason);
    }

    private static void run(WorldKit kit, Block block) throws IOException {
        World world = block.getWorld();
        var at = block.getLocation();
        check(
                block.getType() == Material.AIR
                        && world.getHighestBlockYAt(8, 8) < block.getY() - 6
                        && world.getNearbyEntities(at, 8, 8, 8).isEmpty(),
                "Site occupied");
        var id = UUID.randomUUID();
        var info =
                new PlotInfo(
                        0,
                        id,
                        "Trial",
                        0,
                        0,
                        1,
                        "tropical",
                        VisitPolicy.PRIVATE,
                        0,
                        world.getName(),
                        8,
                        8,
                        8,
                        8,
                        8,
                        block.getY(),
                        8,
                        0,
                        Set.of());
        var store = PlotStore.isolated(kit, info);
        var housing =
                new HousingManager(
                        kit,
                        new ServerRouter(kit),
                        uuid -> CompletableFuture.completedFuture(0),
                        store);
        var decor =
                new DecorManager(
                        kit,
                        housing,
                        Payments.create(kit),
                        uuid -> CompletableFuture.completedFuture(0));
        var placement = decor.placement();
        var crafting = (DecorCrafting) decor.crafting();
        var protection = (PlotProtection) housing.protection();
        check(!placement.tagged(block), "Existing tag");
        var above = block.getRelative(BlockFace.UP);
        var below = block.getRelative(BlockFace.DOWN);
        for (var lamp : List.of(above, below))
            check(lamp.getType() == Material.AIR && !placement.tagged(lamp), "Lamp site");
        var data = container();
        var normal = new ItemStack[36];
        normal[0] = ItemStack.of(Material.FISHING_ROD);
        var bag = Bukkit.createInventory(null, 36);
        bag.setContents(DockBag.exchange(data, normal, 0, true).items());
        Player player = actor(id, at, bag, data);
        check(DockTool.issue(player) && !DockTool.issue(player), "Repeated issue");
        var tool = Objects.requireNonNull(bag.getItem(0));
        check(DockTool.matches(tool) && decor.isDecor(tool), "Tool marker");
        var recipes = new DockCheck(kit, decor, crafting);
        try {
            for (var type : List.of(Material.STONE, Material.RED_STAINED_GLASS, Material.DIRT)) {
                block.setType(type, false);
                var damage = new BlockDamageEvent(player, block, BlockFace.UP, tool, false);
                protection.onTool(damage);
                check(!damage.isCancelled() && damage.getInstaBreak(), "Slow " + type);
            }
            var guest = actor(UUID.randomUUID(), at, bag, data);
            var denied = new BlockDamageEvent(guest, block, BlockFace.UP, tool, false);
            protection.onTool(denied);
            check(denied.isCancelled() && !denied.getInstaBreak(), "Guest speed");
            for (int n = 0; n < 4; n++) {
                block.setType(Material.JUNGLE_LOG, false);
                harvest(player, block, tool, protection, placement, crafting);
            }
            var logs = require(bag, 1, Material.JUNGLE_LOG, 4);
            var planks = recipes.craft(logs);
            check(planks.getType() == Material.JUNGLE_PLANKS && planks.getAmount() == 4, "Planks");
            int yieldCount = planks.getAmount() * logs.getAmount();
            var air = ItemStack.empty();
            var table = recipes.craft(planks, planks, air, planks, planks);
            check(table.getType() == Material.CRAFTING_TABLE && table.getAmount() == 1, "Table");
            bag.setItem(2, table);
            // Also cover a non-catalogue output (six planks per four stairs).
            var stairs =
                    recipes.craft(planks, air, air, planks, planks, air, planks, planks, planks);
            check(stairs.getType() == Material.JUNGLE_STAIRS && stairs.getAmount() == 4, "Stairs");
            bag.setItem(1, planks.asQuantity(yieldCount - 4 - 6));
            bag.setItem(3, stairs);
            for (int slot = 1; slot <= 3; slot++) {
                var stack = Objects.requireNonNull(bag.getItem(slot)).clone();
                var old = block.getState();
                block.setType(stack.getType(), false);
                var place =
                        new BlockPlaceEvent(
                                block,
                                old,
                                block.getRelative(BlockFace.DOWN),
                                stack.asOne(),
                                player,
                                true,
                                EquipmentSlot.HAND);
                protection.onPlace(place);
                check(!place.isCancelled(), "Placement denied");
                placement.onPlace(place);
                check(!place.isCancelled(), "Decor denied");
                crafting.onPlace(place);
                check(placement.tagged(block), "Placement tag");
                bag.setItem(
                        slot,
                        stack.getAmount() == 1 ? null : stack.asQuantity(stack.getAmount() - 1));
                harvest(player, block, tool, protection, placement, crafting);
                check(stack.equals(bag.getItem(slot)), "Recovery " + slot);
            }
            block.setType(Material.JUNGLE_LEAVES, false);
            var decay = new LeavesDecayEvent(block);
            placement.onDecay(decay);
            check(decay.isCancelled() && block.getType() == Material.AIR, "Decay");
            block.setType(Material.JUNGLE_LEAVES, false);
            placement.tag(block, DockMaterials.lookup(kit, Material.JUNGLE_LEAVES).orElseThrow());
            var placed = new LeavesDecayEvent(block);
            placement.onDecay(placed);
            check(
                    placed.isCancelled()
                            && block.getBlockData()
                                    instanceof org.bukkit.block.data.type.Leaves leaves
                            && leaves.isPersistent(),
                    "Placed leaves");
            placement.untag(block);
            block.setType(Material.AIR, false);
            chair(kit, decor, player, block, protection);
            check(
                    decor.def(bag.getItem(4))
                            .orElseThrow()
                            .id()
                            .equals(HarborId.parse("decor/fishing_chair")),
                    "Chair payout");
            check(bag.getItem(5) == null, "Extra payout");
            block.setType(Material.STONE, false);
            above.setType(Material.LANTERN, false);
            var light =
                    (org.bukkit.block.data.type.Lantern) Material.SOUL_LANTERN.createBlockData();
            light.setHanging(true);
            light.setWaterlogged(true);
            below.setBlockData(light, false);
            for (var lamp : List.of(above, below)) {
                placement.tag(lamp, DockMaterials.lookup(kit, lamp.getType()).orElseThrow());
            }
            harvest(player, block, tool, protection, placement, crafting);
            check(
                    above.getType() == Material.AIR
                            && below.getType() == Material.WATER
                            && !placement.tagged(above)
                            && !placement.tagged(below),
                    "Lantern cleanup");
            require(bag, 5, Material.LANTERN, 1);
            require(bag, 6, Material.SOUL_LANTERN, 1);
            require(bag, 7, Material.STONE, 1);
            check(bag.getItem(8) == null, "Extra lantern");
            var back = DockBag.exchange(data, bag.getContents(), 0, false);
            check(
                    normal[0].equals(back.items()[0])
                            && (back.items()[1] == null || back.items()[1].isEmpty()),
                    "Play inventory");
            var fresh = container();
            fresh.readFromBytes(data.serializeToBytes(), true);
            var reload =
                    DockBag.exchange(
                            fresh,
                            ItemStack.deserializeItemsFromBytes(
                                    ItemStack.serializeItemsAsBytes(back.items())),
                            0,
                            true);
            for (int i = 0; i < 8; i++)
                check(reload.items()[i].equals(bag.getItem(i)), "Reload " + i);
        } finally {
            for (var part : List.of(above, below, block)) {
                placement.untag(part);
                part.setType(Material.AIR, false);
            }
        }
        check(
                !placement.tagged(block)
                        && block.getType() == Material.AIR
                        && world.getNearbyEntities(at, 2, 2, 2).isEmpty(),
                "Site cleanup");
    }

    private static ItemStack require(Inventory bag, int slot, Material type, int count) {
        var item = Objects.requireNonNull(bag.getItem(slot));
        check(item.getType() == type && item.getAmount() == count, "Contents " + slot);
        return item;
    }

    private static void harvest(
            Player player,
            Block block,
            ItemStack tool,
            PlotProtection protection,
            DecorPlacement placement,
            DecorCrafting crafting) {
        var damage = new BlockDamageEvent(player, block, BlockFace.UP, tool, false);
        protection.onTool(damage);
        check(!damage.isCancelled() && damage.getInstaBreak(), "Speed " + block.getType());
        var event = new BlockBreakEvent(block, player);
        protection.onBreak(event);
        check(!event.isCancelled(), "Protected");
        placement.onBreak(event);
        crafting.onBreak(event);
        check(!event.isDropItems() && !placement.tagged(block), "Recovery tag");
        block.setType(Material.AIR, false);
    }

    private static void chair(
            WorldKit kit,
            DecorManager decor,
            Player player,
            Block block,
            PlotProtection protection) {
        var service = kit.api().furniture();
        var at = block.getLocation();
        var stock = decor.def(HarborId.parse("decor/fishing_chair")).orElseThrow();
        var chair = Objects.requireNonNull(stock.furniture());
        check(
                service.place(chair, at, 0, player.getUniqueId())
                        == FurnitureService.PlaceResult.OK,
                "Chair placement");
        try {
            var probe = new BlockBreakEvent(block, player);
            probe.setDropItems(false);
            protection.onBreak(probe);
            check(!probe.isCancelled(), "Chair permission");
            var pickup = new FurnitureRemoveEvent(player, at, chair, decor.item(stock, 1), true);
            decor.placement().onFurnitureRemove(pickup);
            check(pickup.allowed() && !pickup.returnItem(), "Chair return");
        } finally {
            service.furnitureNear(at, 2).stream()
                    .filter(f -> player.getUniqueId().equals(f.owner()))
                    .forEach(f -> service.remove(f.hitbox(), false));
        }
    }

    private static PersistentDataContainer container() {
        return ItemStack.of(Material.PAPER)
                .getItemMeta()
                .getPersistentDataContainer()
                .getAdapterContext()
                .newPersistentDataContainer();
    }

    // Only calls used by the listeners are permitted. Never register the actor with Bukkit.
    private static Player actor(UUID id, Location at, Inventory bag, PersistentDataContainer data) {
        var loader = Player.class.getClassLoader();
        var inventory =
                (PlayerInventory)
                        Proxy.newProxyInstance(
                                loader,
                                new Class<?>[] {PlayerInventory.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "getItemInMainHand" -> bag.getItem(0);
                                            case "getContents" -> bag.getContents();
                                            case "firstEmpty" -> bag.firstEmpty();
                                            case "addItem" ->
                                                    bag.addItem(
                                                            (ItemStack[])
                                                                    Objects.requireNonNull(args)[
                                                                            0]);
                                            case "setItem" -> {
                                                bag.setItem(
                                                        (int) Objects.requireNonNull(args)[0],
                                                        (ItemStack) args[1]);
                                                yield null;
                                            }
                                            default ->
                                                    throw new UnsupportedOperationException(
                                                            method.getName());
                                        });
        return (Player)
                Proxy.newProxyInstance(
                        loader,
                        new Class<?>[] {Player.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getUniqueId" -> id;
                                    case "getGameMode" -> GameMode.SURVIVAL;
                                    case "getLocation" -> at.clone();
                                    case "getWorld" -> at.getWorld();
                                    case "getInventory" -> inventory;
                                    case "getItemOnCursor" -> ItemStack.empty();
                                    case "getPersistentDataContainer" -> data;
                                    case "hasPermission", "isDead" -> false;
                                    case "isOnline" -> true;
                                    case "sendMessage", "sendActionBar" -> null;
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }
}
