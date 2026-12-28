package wiki.creeper.harbor.core.furniture;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.FurnitureService;
import wiki.creeper.harbor.core.api.FurnitureService.PlaceResult;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.Ui;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;
import wiki.creeper.harbor.core.api.event.FurnitureRemoveEvent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Furniture ({@link FurnitureDef}, proposed). One piece of furniture = ItemDisplay (model) +
 * Interaction (click hitbox) + optional barrier blocks (solid) and light blocks (light).
 *
 * <ul>
 *   <li>Place: right-click a block holding a furniture item. Protection is checked with a
 *       BlockPlaceEvent for that block (housing, WorldGuard, etc. block it as usual)
 *   <li>Sit or lie: right-click furniture that has a seat ({@link FurnitureSeats})
 *   <li>Pick up: sneak + right-click. Protection is checked with a BlockBreakEvent for that block,
 *       and only the placer or holders of {@value #MANAGE} can pick it up (for housing, plot build
 *       permission, {@link FurnitureRemoveEvent#setAllowed}). The item used for placement is
 *       returned
 * </ul>
 *
 * The furniture ID, model entity UUID and placement item (serialized) are stored in the
 * Interaction's PDC so it can still be picked up after a server restart.
 */
public final class FurnitureManager implements Listener {

    @SuppressWarnings("deprecation") // Uses a fixed namespace without a plugin instance
    static final NamespacedKey ID = new NamespacedKey("harbor", "furniture");

    @SuppressWarnings("deprecation")
    static final NamespacedKey DISPLAY = new NamespacedKey("harbor", "furniture_display");

    @SuppressWarnings("deprecation")
    static final NamespacedKey ITEM = new NamespacedKey("harbor", "furniture_item");

    @SuppressWarnings("deprecation")
    static final NamespacedKey OWNER = new NamespacedKey("harbor", "furniture_owner");

    /**
     * Facing of the piece (proposed): an Interaction entity comes back from a chunk load with yaw
     * 0, so seats and barrier columns of a turned piece would be worked out along the wrong axis
     * after a restart. Kept in the hitbox data instead (see {@link #placedAt}).
     */
    @SuppressWarnings("deprecation")
    static final NamespacedKey YAW = new NamespacedKey("harbor", "furniture_yaw");

    /** Permission to pick up furniture placed by others. */
    static final String MANAGE = "harbor.furniture.manage";

    /**
     * Ticks after a placement in which the same player cannot place again (proposed value). A held
     * right button repeats every 4 ticks, and the repeat landed on the new barrier and placed a
     * second piece on top of the first.
     */
    private static final int PLACE_COOLDOWN = 6;

    private final Supplier<ContentSnapshot> content;
    private final MessageService messages;
    private final Ui ui;

    /** Sitting and lying. */
    private final FurnitureSeats seats;

    /** Player → server tick of their last placement. */
    private final Map<UUID, Integer> lastPlaced = new HashMap<>();

    /**
     * Player → server tick of their last pick-up, or of the last placement it held back since
     * (proposed). The held right button repeats every 4 ticks, and once the piece is gone the
     * repeat lands on the block behind it and placed the furniture in hand. Placement stays off
     * until the button has been released for {@link #PLACE_COOLDOWN} ticks.
     */
    private final Map<UUID, Integer> lastPickedUp = new HashMap<>();

    private final FurniturePlacement placement;
    private final FurnitureLookup lookup;
    private final FurnitureVisuals visuals;

    /** True while the pick-up protection check (a synthetic BlockBreakEvent) is running. */
    private boolean checking;

    public FurnitureManager(
            Supplier<ContentSnapshot> content, MessageService messages, Ui ui, Tasks tasks) {
        this.content = content;
        this.messages = messages;
        this.ui = ui;
        this.seats = new FurnitureSeats(this::def, (p, key) -> bar(p, key), tasks);
        this.visuals = new FurnitureVisuals(this, tasks);
        this.placement = new FurniturePlacement(this, visuals);
        this.lookup = new FurnitureLookup(this);
    }

    private void bar(Player player, String key, TagResolver... resolvers) {
        ui.actionBar(player, messages.get(key, resolvers));
    }

    public Optional<FurnitureDef> def(HarborId id) {
        return content.get().get(FurnitureDef.TYPE, id);
    }

    public List<FurnitureDef> all() {
        return content.get().all(FurnitureDef.TYPE).values().stream()
                .sorted(java.util.Comparator.comparing(FurnitureDef::id))
                .toList();
    }

    public ItemStack item(FurnitureDef def) {
        ItemStack stack = look(def);
        stack.setData(
                DataComponentTypes.ITEM_NAME,
                messages.get("furniture.item_name", Placeholder.unparsed("name", def.name())));
        stack.setData(
                DataComponentTypes.LORE,
                io.papermc.paper.datacomponent.item.ItemLore.lore(
                        List.of(
                                messages.get(
                                        def.seat() == null
                                                ? "furniture.lore"
                                                : def.lie() != null
                                                        ? "furniture.lore_bed"
                                                        : "furniture.lore_seat"))));
        String id = def.id().toString();
        stack.editPersistentDataContainer(pdc -> pdc.set(ID, PersistentDataType.STRING, id));
        return stack;
    }

    /** Item with only the model applied (for the ItemDisplay). */
    ItemStack look(FurnitureDef def) {
        Material base = Material.matchMaterial(def.baseItem());
        ItemStack stack = ItemStack.of(base != null && base.isItem() ? base : Material.PAPER);
        ItemModels.apply(stack, def.model(), content.get());
        return stack;
    }

    public Optional<HarborId> idOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        String raw = stack.getPersistentDataContainer().get(ID, PersistentDataType.STRING);
        return raw == null ? Optional.empty() : HarborId.tryParse(raw);
    }

    // ------------------------------------------------------------------ Placement

    enum BlockUse {
        PASS,
        USE,
        CANCEL,
        PLACE
    }

    static BlockUse blockUse(boolean holding, boolean sneaking, boolean barrier) {
        if (barrier && (sneaking || !holding)) return BlockUse.USE;
        if (!holding) return BlockUse.PASS;
        // A held sneak-click must never place a piece and immediately recover it.
        return sneaking ? BlockUse.CANCEL : BlockUse.PLACE;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack hand = player.getInventory().getItemInMainHand();
        Optional<FurnitureDef> def = idOf(hand).flatMap(this::def);
        Block clicked = event.getClickedBlock();
        // The barrier of solid furniture stands where its hitbox is and takes the click: treat it
        // as the furniture (sneak = pick up, otherwise sit). Holding furniture without sneaking
        // still places on top.
        Optional<Interaction> barrierOf =
                clicked == null ? Optional.empty() : boxOfBarrier(clicked);
        BlockUse action = blockUse(def.isPresent(), player.isSneaking(), barrierOf.isPresent());
        if (action == BlockUse.PASS || clicked == null) return;
        event.setCancelled(true);
        if (action == BlockUse.USE) {
            use(player, barrierOf.orElseThrow());
            return;
        }
        if (action == BlockUse.CANCEL) return;
        int now = Bukkit.getCurrentTick();
        Integer last = lastPlaced.get(player.getUniqueId());
        if (last != null && now - last < PLACE_COOLDOWN) {
            return;
        }
        Integer picked = lastPickedUp.get(player.getUniqueId());
        if (picked != null) {
            if (now - picked < PLACE_COOLDOWN) {
                // Still the click (or held button) that picked furniture up: wait for release
                lastPickedUp.put(player.getUniqueId(), now);
                return;
            }
            lastPickedUp.remove(player.getUniqueId());
        }
        Block target =
                clicked.isReplaceable() ? clicked : clicked.getRelative(event.getBlockFace());
        if (def.get().lie() != null && def.get().solid()) {
            target = BedLayout.settle(target);
        }
        float yaw = feet(player).getYaw() + 180f;
        if (def.get().wallOffset() > 0 && !clicked.isReplaceable()) {
            yaw = wallYaw(event.getBlockFace(), yaw);
        }
        PlaceResult result =
                place(player, hand, def.get(), clicked, target, yaw, player.getUniqueId());
        switch (result) {
            case OK -> {
                if (lastPlaced.size() > 256) {
                    lastPlaced.clear();
                }
                lastPlaced.put(player.getUniqueId(), now);
                if (player.getGameMode() != GameMode.CREATIVE) {
                    hand.setAmount(hand.getAmount() - 1);
                }
            }
            case NO_SPACE -> bar(player, "furniture.no_space");
            case OCCUPIED -> bar(player, "furniture.occupied");
            case NO_PERMISSION -> bar(player, "furniture.no_place");
            case UNKNOWN, CANCELLED -> {}
        }
    }

    PlaceResult place(
            @Nullable Player actor,
            @Nullable ItemStack hand,
            FurnitureDef def,
            Block against,
            Block target,
            float rawYaw,
            @Nullable UUID owner) {
        return placement.place(actor, hand, def, against, target, rawYaw, owner);
    }

    static Location spanCenter(Location base, double shift, boolean solid) {
        return FurniturePlacement.spanCenter(base, shift, solid);
    }

    static float wallYaw(BlockFace face, float fallback) {
        return FurniturePlacement.wallYaw(face, fallback);
    }

    static float snap(float yaw, int steps) {
        return FurniturePlacement.snap(yaw, steps);
    }

    // ------------------------------------------------------------------ Sitting and pickup

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Interaction box) || !isFurniture(box)) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        use(event.getPlayer(), box);
    }

    /** A player's right-click on furniture (its hitbox or its barrier): sneak picks it up. */
    void use(Player player, Interaction box) {
        if (!box.isValid()) return;
        HarborId id = furnitureOf(box).orElse(null);
        if (id == null
                || !new FurnitureInteractEvent(player, box, placedAt(box), id, player.isSneaking())
                        .callEvent()) {
            return;
        }
        Optional<FurnitureDef> def = def(id);
        if (player.isSneaking()) {
            remove(player, box);
        } else if (def.isPresent() && def.get().seat() != null) {
            seats.sit(player, box, def.get());
        } else if (isCreeperPlush(id)) {
            visuals.hiss(box);
        }
    }

    static boolean isCreeperPlush(HarborId id) {
        return switch (id.toString()) {
            case "harbor:furniture/creeper_plushie", "harbor:furniture/large_creeper_plushie" ->
                    true;
            default -> false;
        };
    }

    /** Picks the furniture up for a player (protection, owner and remove events apply). */
    void remove(Player player, Interaction box) {
        if (!box.isValid()) return;
        Location base = placedAt(box);
        Block block = base.getBlock();
        BlockBreakEvent check = new BlockBreakEvent(block, player);
        check.setDropItems(false);
        check.setExpToDrop(0);
        boolean allowed;
        checking = true;
        try {
            allowed = check.callEvent();
        } finally {
            checking = false;
        }
        if (!box.isValid()) return;
        if (!allowed) {
            bar(player, "furniture.no_remove");
            return;
        }
        HarborId id = furnitureOf(box).orElse(null);
        if (id == null) {
            return;
        }
        Optional<FurnitureDef> def = def(id);
        ItemStack item = placedItem(box, id);
        String owner = box.getPersistentDataContainer().get(OWNER, PersistentDataType.STRING);
        boolean mine = player.getUniqueId().toString().equals(owner);
        FurnitureRemoveEvent removing =
                new FurnitureRemoveEvent(
                        player, base, id, item, mine || player.hasPermission(MANAGE));
        if (!removing.callEvent() || !box.isValid()) {
            return;
        }
        if (!removing.allowed()) {
            bar(player, "furniture.no_remove");
            return;
        }
        despawn(box, id);
        if (lastPickedUp.size() > 256) {
            lastPickedUp.clear();
        }
        lastPickedUp.put(player.getUniqueId(), Bukkit.getCurrentTick());
        if (removing.returnItem()) {
            for (ItemStack left : player.getInventory().addItem(item).values()) {
                player.getWorld().dropItem(feet(player), left);
            }
        }
        bar(
                player,
                "furniture.removed",
                Placeholder.unparsed(
                        "name",
                        def.map(FurnitureDef::name)
                                .orElseGet(
                                        () -> messages.plainText("display_fallback.furniture"))));
    }

    /** Item stored at placement (or a fresh one if it cannot be read). */
    private ItemStack placedItem(Interaction box, HarborId id) {
        Optional<ItemStack> stored = storedItem(box);
        if (stored.isPresent()) {
            return stored.get();
        }
        return def(id).map(this::item).orElseGet(() -> ItemStack.of(Material.PAPER));
    }

    /** Removes the model, seat, barrier and light blocks and the hitbox, with the break sound. */
    private void despawn(Interaction box, HarborId id) {
        Location base = placedAt(box);
        Block block = base.getBlock();
        Optional<FurnitureDef> def = def(id);
        String displayId = box.getPersistentDataContainer().get(DISPLAY, PersistentDataType.STRING);
        entity(displayId).ifPresent(Entity::remove);
        seats.clear(box.getUniqueId());
        int solid = def.map(FurnitureDef::solidCells).orElse(0);
        List<Block> columns =
                def.map(d -> FurniturePlacement.columns(base, d)).orElse(List.of(block));
        if (def.isPresent() && BedLayout.legacy(box, def.get())) {
            solid = 2;
            columns = BedLayout.columns(base, def.get().span(), true);
        }
        for (Block column : columns) {
            for (int i = 0; i < Math.max(solid, 1); i++) {
                Block cell = column.getRelative(BlockFace.UP, i);
                if (cell.getType() == Material.BARRIER) {
                    cell.setType(Material.AIR, false);
                }
            }
        }
        BlockData topData = def.map(FurniturePlacement::topData).orElse(null);
        if (topData != null) {
            Block top = feet(box).getBlock().getRelative(BlockFace.UP, Math.max(1, solid));
            if (top.getType() == topData.getMaterial()) {
                top.setType(Material.AIR, false);
            }
        } else if (def.map(FurnitureDef::light).orElse(0) > 0) {
            Block light = block.getRelative(BlockFace.UP, solid);
            if (light.getType() == Material.LIGHT) {
                light.setType(Material.AIR, false);
            }
        }
        box.remove();
        box.getWorld().playSound(base, Sound.BLOCK_WOOD_BREAK, 1f, 1f);
    }

    // ------------------------------------------------------------------ API (FurnitureService)

    /** API placement at a block (see {@link FurnitureService#place}). */
    PlaceResult placeAt(
            @Nullable Player actor, HarborId id, Location at, float yaw, @Nullable UUID owner) {
        Optional<FurnitureDef> def = def(id);
        if (def.isEmpty() || at.getWorld() == null) {
            return PlaceResult.UNKNOWN;
        }
        Block target = at.getBlock();
        return place(
                actor, null, def.get(), target.getRelative(BlockFace.DOWN), target, yaw, owner);
    }

    /** True while the pick-up protection check runs (its BlockBreakEvent is not a real break). */
    boolean checking() {
        return checking;
    }

    Optional<Interaction> boxOfBarrier(Block block) {
        return lookup.boxOfBarrier(block);
    }

    Optional<Interaction> boxOfTop(Block block) {
        return lookup.boxOfTop(block);
    }

    Optional<FurnitureService.Placed> at(Location at) {
        return lookup.at(at);
    }

    Optional<FurnitureService.Placed> of(Entity entity) {
        return lookup.of(entity);
    }

    List<FurnitureService.Placed> near(Location at, double radius) {
        return lookup.near(at, radius);
    }

    List<FurnitureService.Placed> in(Chunk chunk) {
        return lookup.in(chunk);
    }

    /** API removal (see {@link FurnitureService#remove}). */
    Optional<ItemStack> removeByApi(Entity entity, boolean dropItem) {
        Optional<FurnitureService.Placed> found = of(entity);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Interaction box = found.get().hitbox();
        HarborId id = found.get().id();
        ItemStack item = placedItem(box, id);
        Location base = placedAt(box);
        despawn(box, id);
        if (dropItem) {
            box.getWorld().dropItemNaturally(base, item.clone());
        }
        return Optional.of(item);
    }

    /** Listener that turns breaking a furniture barrier into picking the furniture up. */
    public Listener barrierListener() {
        return new FurnitureBarriers(this);
    }

    /** Listener for seats (dismount, suffocation, lying players leaving). */
    public Listener seatListener() {
        return seats;
    }

    /** Clears seats on disable (seats are not saved, but seated players are dismounted). */
    public void shutdown() {
        visuals.shutdown();
        seats.shutdown();
    }

    /**
     * Brings loaded furniture models in line with their definition's glow, scale and model yaw
     * (placed before they were set, or changed since). Runs on chunk entity load and once at
     * startup.
     */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        event.getEntities().forEach(visuals::syncGlow);
    }

    /** {@link #onEntitiesLoad} for entities already loaded when the plugin enables. */
    public void syncLoaded() {
        visuals.syncLoaded();
    }

    static boolean particleDue(int tick, boolean leaves) {
        return FurnitureVisuals.particleDue(tick, leaves);
    }

    static boolean isFurniture(Entity e) {
        return e.getPersistentDataContainer().has(ID, PersistentDataType.STRING);
    }

    static Optional<HarborId> furnitureOf(Entity e) {
        String raw = e.getPersistentDataContainer().get(ID, PersistentDataType.STRING);
        return raw == null ? Optional.empty() : HarborId.tryParse(raw);
    }

    private static Optional<ItemStack> storedItem(Entity box) {
        byte[] bytes = box.getPersistentDataContainer().get(ITEM, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(ItemStack.deserializeBytes(bytes));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    static Optional<Entity> entity(@Nullable String uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(Bukkit.getEntity(UUID.fromString(uuid)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Where a piece stands, with its facing: the yaw stored at placement, or for pieces placed
     * before it was stored, the model display's yaw (turned half a turn from the facing, and kept
     * across chunk loads). The hitbox's own yaw is not trusted (it reloads as 0).
     */
    static Location placedAt(Interaction box) {
        Location at = feet(box);
        PersistentDataContainer pdc = box.getPersistentDataContainer();
        Float stored = pdc.get(YAW, PersistentDataType.FLOAT);
        if (stored != null) {
            at.setYaw(stored);
            return at;
        }
        Optional<Entity> display = entity(pdc.get(DISPLAY, PersistentDataType.STRING));
        if (display.isPresent()) {
            float yaw = feet(display.get()).getYaw() - 180f;
            at.setYaw(((yaw % 360f) + 360f) % 360f);
        }
        return at;
    }

    static Location feet(Entity entity) {
        return Objects.requireNonNull(entity.getLocation());
    }
}
