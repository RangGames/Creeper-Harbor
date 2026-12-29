package wiki.creeper.harbor.world.housing;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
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
                                                        "Dock trial PASS tool=1 visitorDenied=true timed=wood,stone,glass,dirt natural=grass,stone,glass,clay logs=4 planks=6 table=1 stairs=4 leafDrops=0 chair=1 lanterns=2 bagReload=1 cleaned=true");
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
                        // Keep the build site outside the protected spawn column (Y ± 1).
                        block.getY() + 2,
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
        var safety = (DockSafety) housing.safety();
        safety.feed(player);
        check(
                player.getFoodLevel() == 20
                        && player.getSaturation() >= 5
                        && player.getExhaustion() == 0,
                "Feed");
        var hunger = new org.bukkit.event.entity.FoodLevelChangeEvent(player, 18, null);
        safety.onFood(hunger);
        check(hunger.isCancelled(), "Hunger");
        var cost =
                new org.bukkit.event.entity.EntityExhaustionEvent(
                        player,
                        org.bukkit.event.entity.EntityExhaustionEvent.ExhaustionReason.BLOCK_MINED,
                        1);
        safety.onExhaustion(cost);
        check(cost.isCancelled(), "Exhaustion");
        var menu = wiki.creeper.harbor.core.HarborCoreBootstrap.registeredMenu();
        if (menu != null)
            kit.log()
                    .info(
                            "Dock menu runtime: {} buttons, tool={}, return={}",
                            menu.buttons().size(),
                            menu.buttons().stream().anyMatch(b -> b.command().equals("부두 도구")),
                            menu.buttons().stream()
                                    .anyMatch(
                                            b ->
                                                    b.command().equals("부두 나가기")
                                                            && b.skin().equals("blue")
                                                            && b.icon().equals("squid")));
        else kit.log().warn("No registered dock menu");
        var router = new ServerRouter(kit);
        var returns = new HousingReturn(kit, router);
        var visit =
                new ServerRouter.Destination(world.getName(), at.getX(), at.getY(), at.getZ(), 0);
        check(router.send(player, visit, null, "housing"), "Direct visit");
        var fallbackPoint = returns.destination(Optional.empty());
        var stale =
                returns.destination(
                        Optional.of(
                                "{\"server\":\"island\",\"world\":\"island_port\",\"x\":1,\"y\":1,\"z\":-9,\"yaw\":0}"));
        check(
                (fallbackPoint == null) == returns.dedicated()
                        && Objects.equals(fallbackPoint, stale),
                "Stale return");
        var point =
                Objects.requireNonNull(
                        returns.destination(
                                Optional.of(
                                        "{\"server\":\"play\",\"world\":\"world\",\"x\":2,\"y\":52,\"z\":3,\"yaw\":15}")));
        check(
                point.server().equals("play") && point.to().z() == 3 && point.to().yaw() == 15,
                "Return lookup");
        kit.log()
                .info(
                        "Dock routes PASS remembered={} fallback={}",
                        point.server(),
                        fallbackPoint == null ? "lobby" : fallbackPoint.server());
        check(
                DockTool.issue(player, DockTool.Mode.PRECISE)
                        && !DockTool.issue(player, DockTool.Mode.PRECISE),
                "Repeated issue");
        var legacy = Objects.requireNonNull(bag.getItem(0)).clone();
        legacy.editPersistentDataContainer(
                dataTag -> dataTag.remove(new NamespacedKey("harbor-world", "dock_speed")));
        legacy.resetData(io.papermc.paper.datacomponent.DataComponentTypes.TOOL);
        bag.setItem(0, legacy);
        DockTool.upgrade(player);
        var tool = Objects.requireNonNull(bag.getItem(0));
        check(DockTool.matches(tool) && decor.isDecor(tool), "Tool marker");
        check(DockTool.mode(tool) == DockTool.Mode.PRECISE, "Legacy speed");
        var recipes = new DockCheck(kit, decor, crafting);
        try {
            boundary(kit, housing, player, block, protection, placement);
            below.setType(Material.STONE, false);
            safety.rememberDeath(player);
            var first = respawn(safety, player);
            check(first.getBlock().equals(block) && DockSafety.safe(first), "Dock respawn");
            above.setType(Material.STONE, false);
            check(!DockSafety.safe(first), "Blocked head");
            safety.rememberDeath(player);
            var again = respawn(safety, player);
            check(
                    world.equals(again.getWorld())
                            && !again.getBlock().equals(block)
                            && DockSafety.safe(again),
                    "Repeated death");
            above.setType(Material.AIR, false);
            below.setType(Material.MAGMA_BLOCK, false);
            check(!DockSafety.safe(first), "Magma floor");
            below.setType(Material.WATER, false);
            check(!DockSafety.safe(first), "Wet floor");
            below.setType(Material.AIR, false);
            check(!DockSafety.safe(first), "No floor");
            safety.rememberDeath(player);
            var fallback = respawn(safety, player);
            check(
                    safety.staging(Objects.requireNonNull(fallback.getWorld()))
                            && DockSafety.safe(fallback),
                    "Transfer landing");
            kit.log()
                    .info(
                            "Dock safety PASS food=20 respawn=2 fallback={} floor={}",
                            Objects.requireNonNull(fallback.getWorld()).getName(),
                            fallback.getBlockY());
            int checked = 0;
            for (var mode : DockTool.Mode.values()) {
                if (mode != DockTool.Mode.PRECISE)
                    check(DockTool.issue(player, mode), "Mode change");
                tool = Objects.requireNonNull(bag.getItem(0));
                check(DockTool.mode(tool) == mode && bag.getItem(1) == null, "Single slot");
                check(!DockTool.issue(player, mode), "Repeated speed");
                var restored = ItemStack.deserializeBytes(tool.serializeAsBytes());
                check(DockTool.mode(restored) == mode && restored.equals(tool), "Saved speed");
                for (var stock :
                        kit.api()
                                .content()
                                .snapshot()
                                .all(wiki.creeper.harbor.world.content.DecorDef.TYPE)
                                .values()) {
                    if (stock.kind() != wiki.creeper.harbor.world.content.DecorDef.Kind.BLOCK
                            || stock.material() == null) continue;
                    var mat = Objects.requireNonNull(Material.matchMaterial(stock.material()));
                    if (mat.getHardness() > 0) {
                        check(timed(restored, mat), "Catalogue speed " + mat);
                        checked++;
                    }
                }
                block.setType(Material.TORCH, false);
                var zero = new BlockDamageEvent(player, block, BlockFace.UP, restored, true);
                protection.onTool(zero);
                protection.abort(new BlockDamageAbortEvent(player, block, restored));
                check(zero.isCancelled() == (mode != DockTool.Mode.INSTANT), "Zero hardness");
                for (var type :
                        List.of(
                                Material.STONE,
                                Material.RED_STAINED_GLASS,
                                Material.DIRT,
                                Material.JUNGLE_LOG)) {
                    block.setType(type, false);
                    var damage = new BlockDamageEvent(player, block, BlockFace.UP, restored, false);
                    protection.onTool(damage);
                    check(
                            !damage.isCancelled()
                                    && damage.getInstaBreak() == (mode == DockTool.Mode.INSTANT)
                                    && timed(restored, block.getType()),
                            "Speed " + type);
                }
            }
            kit.log()
                    .info(
                            "Dock speeds PASS modes=3 materials=4 slot=0 restored=3 zero=3 catalogue={}",
                            checked);
            FleetToolTrial.run(kit, block, player);
            var guest = actor(UUID.randomUUID(), at, bag, data);
            var denied = new BlockDamageEvent(guest, block, BlockFace.UP, tool, false);
            protection.onTool(denied);
            check(denied.isCancelled() && !denied.getInstaBreak(), "Guest speed");
            for (int i = 1; i < bag.getSize(); i++) bag.setItem(i, ItemStack.of(Material.DIRT));
            check(DockTool.issue(player, DockTool.Mode.FAST), "Resume second speed");
            for (int i = 1; i < bag.getSize(); i++) {
                require(bag, i, Material.DIRT, 1);
                bag.clear(i);
            }
            tool = Objects.requireNonNull(bag.getItem(0));
            var plain = tool;
            var silk = tool.clone();
            silk.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH, 1);
            for (boolean tagged : List.of(false, true)) {
                for (var held : List.of(plain, silk)) {
                    bag.setItem(0, held);
                    for (var type :
                            List.of(
                                    Material.GRASS_BLOCK,
                                    Material.STONE,
                                    Material.GLASS,
                                    Material.CLAY)) {
                        block.setType(type, false);
                        if (tagged)
                            placement.tag(block, DockMaterials.lookup(kit, type).orElseThrow());
                        harvest(player, block, held, protection, placement, crafting);
                        Material expected =
                                held.equals(silk)
                                        ? type
                                        : switch (type) {
                                            case GRASS_BLOCK -> Material.DIRT;
                                            case STONE -> Material.COBBLESTONE;
                                            case CLAY -> Material.CLAY_BALL;
                                            default -> Material.AIR;
                                        };
                        if (expected.isAir()) check(bag.getItem(1) == null, "Unexpected glass");
                        else {
                            var drop =
                                    require(
                                            bag,
                                            1,
                                            expected,
                                            expected == Material.CLAY_BALL ? 4 : 1);
                            check(decor.isDecor(drop), "Untagged loot");
                        }
                        check(bag.getItem(2) == null, "Double payout");
                        bag.clear(1);
                    }
                }
            }
            bag.setItem(0, ItemStack.of(Material.WOODEN_SHOVEL));
            block.setType(Material.STONE, false);
            var wrong = new BlockBreakEvent(block, player);
            protection.onBreak(wrong);
            check(!wrong.isCancelled(), "Wrong tool cancellation");
            placement.onBreak(wrong);
            check(!wrong.isDropItems() && bag.getItem(1) == null, "Wrong tool refund");
            block.setType(Material.AIR, false);
            bag.setItem(0, plain);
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
            require(bag, 7, Material.COBBLESTONE, 1);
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

    private static void boundary(
            WorldKit kit,
            HousingManager housing,
            Player player,
            Block block,
            PlotProtection protection,
            DecorPlacement placement) {
        var planks = ItemStack.of(Material.OAK_PLANKS);
        for (var face : List.of(BlockFace.EAST, BlockFace.WEST, BlockFace.NORTH, BlockFace.SOUTH)) {
            var outside = block.getRelative(face);
            check(outside.getType() == Material.AIR && !placement.tagged(outside), "Edge site");
            var old = outside.getState();
            try {
                outside.setType(Material.STONE, false);
                var denied =
                        new BlockPlaceEvent(
                                outside, old, block, planks, player, true, EquipmentSlot.HAND);
                protection.onPlace(denied);
                check(denied.isCancelled(), "Outside placement");
                housing.onMove(
                        new PlayerMoveEvent(player, block.getLocation(), outside.getLocation()));
                check(player.getGameMode() == GameMode.ADVENTURE, "Leaving plot");
                housing.onMove(
                        new PlayerMoveEvent(player, outside.getLocation(), block.getLocation()));
                check(player.getGameMode() == GameMode.SURVIVAL, "Returning within chunk");
                var click =
                        new PlayerInteractEvent(
                                player,
                                Action.RIGHT_CLICK_BLOCK,
                                planks,
                                outside,
                                face.getOppositeFace(),
                                EquipmentSlot.HAND);
                protection.onInteract(click);
                check(
                        click.useInteractedBlock() != Event.Result.DENY
                                && click.useItemInHand() != Event.Result.DENY,
                        "Inward face");
                click.setUseItemInHand(Event.Result.DENY);
                protection.onInteract(click);
                check(click.useItemInHand() == Event.Result.DENY, "Existing denial");
                outside.setType(Material.CRAFTING_TABLE, false);
                var use =
                        new PlayerInteractEvent(
                                player,
                                Action.RIGHT_CLICK_BLOCK,
                                planks,
                                outside,
                                face.getOppositeFace(),
                                EquipmentSlot.HAND);
                protection.onInteract(use);
                check(
                        use.useInteractedBlock() == Event.Result.DENY
                                && use.useItemInHand() == Event.Result.DENY,
                        "Protected workbench");
                outside.setType(Material.STONE, false);
                var original = block.getState();
                block.setType(Material.OAK_PLANKS, false);
                var inside =
                        new BlockPlaceEvent(
                                block, original, outside, planks, player, true, EquipmentSlot.HAND);
                protection.onPlace(inside);
                check(
                        !inside.isCancelled() && block.getType() == Material.OAK_PLANKS,
                        "Inside after denial");
                block.setType(Material.AIR, false);
            } finally {
                outside.setType(Material.AIR, false);
            }
        }
        kit.log()
                .info(
                        "Dock boundary PASS sides=4 outsideDenied=4 insideAllowed=4 modes=8 supportProtected=4");
    }

    private static Location respawn(DockSafety safety, Player player) {
        var event =
                new PlayerRespawnEvent(
                        player,
                        Bukkit.getWorlds().getFirst().getSpawnLocation(),
                        false,
                        false,
                        false,
                        PlayerRespawnEvent.RespawnReason.DEATH);
        safety.onRespawn(event);
        return event.getRespawnLocation();
    }

    private static ItemStack require(Inventory bag, int slot, Material type, int count) {
        var item = Objects.requireNonNull(bag.getItem(slot));
        check(item.getType() == type && item.getAmount() == count, "Contents " + slot);
        return item;
    }

    private static boolean timed(ItemStack item, Material material) {
        var tool =
                Objects.requireNonNull(
                        item.getData(io.papermc.paper.datacomponent.DataComponentTypes.TOOL));
        var key =
                io.papermc.paper.registry.TypedKey.create(
                        io.papermc.paper.registry.RegistryKey.BLOCK, material.getKey());
        for (var rule : tool.rules()) {
            if (!rule.blocks().contains(key)) continue;
            float speed = Objects.requireNonNull(rule.speed());
            double ticks = Math.ceil(material.getHardness() * 30 / speed);
            return ticks == Math.max(1, DockTool.mode(item).ticks);
        }
        return false;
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
        check(
                !damage.isCancelled() && !damage.getInstaBreak() && timed(tool, block.getType()),
                "Speed " + block.getType());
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
    @SuppressWarnings("ReferenceEquality") // Calling proxy.equals here would recurse.
    private static Player actor(UUID id, Location at, Inventory bag, PersistentDataContainer data) {
        var loader = Player.class.getClassLoader();
        GameMode[] mode = {GameMode.SURVIVAL};
        float[] vitals = {1, 0, 3};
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
                                    // Action bar throttling stores recipients in a WeakHashMap.
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == Objects.requireNonNull(args)[0];
                                    case "toString" -> "DockTrial-" + id;
                                    case "getUniqueId" -> id;
                                    case "getMaximumAir" -> 300;
                                    case "setRemainingAir", "setFallDistance" -> null;
                                    case "getFoodLevel" -> (int) vitals[0];
                                    case "getSaturation" -> vitals[1];
                                    case "getExhaustion" -> vitals[2];
                                    case "setFoodLevel", "setSaturation", "setExhaustion" -> {
                                        int i =
                                                switch (method.getName()) {
                                                    case "setFoodLevel" -> 0;
                                                    case "setSaturation" -> 1;
                                                    default -> 2;
                                                };
                                        vitals[i] =
                                                ((Number) Objects.requireNonNull(args)[0])
                                                        .floatValue();
                                        yield null;
                                    }
                                    case "teleportAsync" -> {
                                        check(
                                                at.equals(Objects.requireNonNull(args)[0]),
                                                "Visit target");
                                        yield CompletableFuture.completedFuture(true);
                                    }
                                    case "getGameMode" -> mode[0];
                                    case "setGameMode" -> {
                                        mode[0] = (GameMode) Objects.requireNonNull(args)[0];
                                        yield null;
                                    }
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
