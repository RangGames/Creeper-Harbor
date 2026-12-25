package wiki.creeper.harbor.core.furniture;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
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
import wiki.creeper.harbor.core.api.event.FurniturePlaceEvent;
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
    private static final NamespacedKey DISPLAY = new NamespacedKey("harbor", "furniture_display");

    @SuppressWarnings("deprecation")
    private static final NamespacedKey ITEM = new NamespacedKey("harbor", "furniture_item");

    @SuppressWarnings("deprecation")
    private static final NamespacedKey OWNER = new NamespacedKey("harbor", "furniture_owner");

    /**
     * Facing of the piece (proposed): an Interaction entity comes back from a chunk load with yaw
     * 0, so seats and barrier columns of a turned piece would be worked out along the wrong axis
     * after a restart. Kept in the hitbox data instead (see {@link #placedAt}).
     */
    @SuppressWarnings("deprecation")
    private static final NamespacedKey YAW = new NamespacedKey("harbor", "furniture_yaw");

    /** Light of glowing furniture models: full block and sky light whatever the world light. */
    private static final Display.Brightness GLOW = new Display.Brightness(15, 15);

    /** Permission to pick up furniture placed by others. */
    static final String MANAGE = "harbor.furniture.manage";

    /** Radius checked for other furniture in the same block. */
    private static final double OCCUPIED_RADIUS = 0.45;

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

    /**
     * Ticks between two motion updates of a spinning or floating model (proposed). The client
     * interpolates the transformation over the same ticks, so the motion is smooth.
     */
    private static final int MOTION_PERIOD = 4;

    /** Motion updates between two puffs of a piece's particle (proposed: soft, not a stream). */
    private static final int PARTICLE_EVERY = 2;

    /** Fresh green tint for furniture using tinted_leaves (proposed value). */
    private static final Color LEAF_GREEN = Color.fromRGB(0x61BC40);

    /** Loaded models of furniture that moves or sparkles (proposed); dropped once unloaded. */
    private final Set<ItemDisplay> lively = new HashSet<>();

    private final Tasks tasks;
    private final Set<UUID> hissing = new HashSet<>();
    private final BukkitTask livelyTask;

    private int livelyTicks;

    /** True while the pick-up protection check (a synthetic BlockBreakEvent) is running. */
    private boolean checking;

    public FurnitureManager(
            Supplier<ContentSnapshot> content, MessageService messages, Ui ui, Tasks tasks) {
        this.tasks = tasks;
        this.content = content;
        this.messages = messages;
        this.ui = ui;
        this.seats = new FurnitureSeats(this::def, (p, key) -> bar(p, key), tasks);
        this.livelyTask = tasks.timer(MOTION_PERIOD, MOTION_PERIOD, this::animate);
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
    private ItemStack look(FurnitureDef def) {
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

    /**
     * Placement shared by players and the API: space check → occupied check → protection check
     * (only with an acting player) → FurniturePlaceEvent → spawn. Takes no item.
     *
     * @param actor acting player (protection check and event), or null
     * @param hand item used (stored for pick-up), or null for a fresh furniture item
     * @param rawYaw facing before snapping
     */
    PlaceResult place(
            @Nullable Player actor,
            @Nullable ItemStack hand,
            FurnitureDef def,
            Block against,
            Block target,
            float rawYaw,
            @Nullable UUID owner) {
        float yaw = snap(rawYaw, def.rotation());
        Location base = target.getLocation().add(0.5, 0, 0.5);
        base.setYaw(yaw);
        // A piece spanning several blocks (proposed) stands centred on them: the placed block
        // and the ones to the placer's right
        Location center = spanCenter(base, def);
        List<Block> columns = columns(center, def);
        boolean bed = def.lie() != null && def.solid();
        if (bed && !columns.stream().allMatch(BedLayout::supported)) {
            return PlaceResult.NO_SPACE;
        }
        List<Block> cells = new ArrayList<>();
        for (Block column : columns) {
            for (int i = 0; i < Math.max(1, def.solidCells()); i++) {
                cells.add(column.getRelative(BlockFace.UP, i));
            }
        }
        // A top block (proposed) takes the light block's place, so the cell must be free
        BlockData topData = topData(def);
        Block topCell =
                topData == null
                        ? null
                        : center.getBlock()
                                .getRelative(BlockFace.UP, Math.max(1, def.solidCells()));
        Block light =
                def.light() > 0 && topCell == null
                        ? target.getRelative(BlockFace.UP, def.solidCells())
                        : null;
        List<Block> needed = new ArrayList<>(cells);
        for (Block extra : new Block[] {light, topCell}) {
            if (extra != null && !needed.contains(extra)) {
                needed.add(extra);
            }
        }
        for (Block b : needed) {
            if (!b.isReplaceable()) {
                return PlaceResult.NO_SPACE;
            }
        }
        World world = target.getWorld();
        for (Block column : columns) {
            if (hitboxIn(column).isPresent()) {
                return PlaceResult.OCCUPIED;
            }
        }
        ItemStack stored = hand != null ? hand.clone() : item(def);
        stored.setAmount(1);
        if (actor != null) {
            for (Block checked : bed ? columns : List.of(target)) {
                BlockPlaceEvent check =
                        new BlockPlaceEvent(
                                checked,
                                checked.getState(),
                                against,
                                stored.clone(),
                                actor,
                                true,
                                EquipmentSlot.HAND);
                if (!check.callEvent() || !check.canBuild()) {
                    return PlaceResult.NO_PERMISSION;
                }
            }
        }
        if (!new FurniturePlaceEvent(actor, base, def.id(), yaw).callEvent()) {
            return PlaceResult.CANCELLED;
        }
        ItemStack look = look(def);
        String id = def.id().toString();
        float scale = (float) def.scale();
        float modelYaw = (float) Math.toRadians(def.yaw());
        // Item displays render the model's front opposite to the entity's facing, so the display
        // is turned half a turn to show the front toward the piece's facing (the placer)
        Location shown = center.clone().add(0, def.offsetY(), 0);
        shown.setYaw(yaw + 180f);
        ItemDisplay display =
                world.spawn(
                        shown,
                        ItemDisplay.class,
                        e -> {
                            e.setItemStack(look);
                            e.setPersistent(true);
                            if (def.glow()) {
                                e.setBrightness(GLOW);
                            }
                            if (scale != 1f || modelYaw != 0f || def.wallOffset() > 0) {
                                // Model yaw (proposed): turns the model within the piece, for
                                // models drawn facing sideways
                                e.setTransformation(modelTransform(def));
                            }
                            e.getPersistentDataContainer().set(ID, PersistentDataType.STRING, id);
                        });
        if (lively(def)) {
            lively.add(display);
        }
        byte[] bytes = stored.serializeAsBytes();
        String ownerId = owner == null ? null : owner.toString();
        world.spawn(
                center,
                Interaction.class,
                e -> {
                    e.setInteractionWidth((float) def.width());
                    e.setInteractionHeight((float) def.height());
                    e.setResponsive(true);
                    e.setPersistent(true);
                    PersistentDataContainer pdc = e.getPersistentDataContainer();
                    pdc.set(ID, PersistentDataType.STRING, id);
                    pdc.set(YAW, PersistentDataType.FLOAT, yaw);
                    pdc.set(DISPLAY, PersistentDataType.STRING, display.getUniqueId().toString());
                    pdc.set(ITEM, PersistentDataType.BYTE_ARRAY, bytes);
                    if (ownerId != null) {
                        pdc.set(OWNER, PersistentDataType.STRING, ownerId);
                    }
                });
        if (def.solidCells() > 0) {
            for (Block cell : cells) {
                cell.setType(Material.BARRIER, false);
            }
        }
        if (topCell != null) {
            topCell.setBlockData(topData, false);
        }
        if (light != null) {
            light.setType(Material.LIGHT, false);
            if (light.getBlockData() instanceof Levelled level) {
                level.setLevel(def.light());
                light.setBlockData(level, false);
            }
        }
        world.playSound(base, Sound.BLOCK_WOOD_PLACE, 1f, 1f);
        return PlaceResult.OK;
    }

    /**
     * The block data of {@link FurnitureDef#topBlock()}, or null when the piece has none or it does
     * not parse.
     */
    static @Nullable BlockData topData(FurnitureDef def) {
        String spec = def.topBlock();
        if (spec == null) {
            return null;
        }
        try {
            return Bukkit.createBlockData(spec);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Centre of a piece facing {@code base}'s yaw that spans {@link FurnitureDef#span()} blocks
     * from {@code base}'s block to the placer's right. For even solid spans the centre stops just
     * short of the block edge, so the hitbox still stands in the placed block (pick-up, barriers
     * and the occupied check find it there). Non-solid signs align exactly on the grid.
     */
    static Location spanCenter(Location base, FurnitureDef def) {
        return spanCenter(base, def.spanShift(), def.solid());
    }

    static Location spanCenter(Location base, double shift, boolean solid) {
        if (shift == 0) {
            return base.clone();
        }
        if (solid && shift % 1.0 != 0) {
            shift -= 0.01;
        }
        double yaw = Math.toRadians(base.getYaw());
        // Facing (-sin, cos) toward the placer; the placer's right is (cos, sin)
        return base.clone()
                .add(Math.round(Math.cos(yaw)) * shift, 0, Math.round(Math.sin(yaw)) * shift);
    }

    /** The blocks a piece centred at {@code center} stands in, from the placed block rightward. */
    static List<Block> columns(Location center, FurnitureDef def) {
        if (def.lie() != null && def.solid()) {
            return BedLayout.columns(center, def.span(), false);
        }
        if (def.footprint() > 1) {
            // A square footprint (proposed) centred on the placed block, whatever the facing
            int r = def.footprint() / 2;
            List<Block> square = new ArrayList<>();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    square.add(center.clone().add(dx, 0, dz).getBlock());
                }
            }
            return square;
        }
        double yaw = Math.toRadians(center.getYaw());
        double rx = Math.round(Math.cos(yaw));
        double rz = Math.round(Math.sin(yaw));
        double first = -def.spanShift();
        if (def.solid() && def.spanShift() % 1.0 != 0) {
            first += 0.01; // undo the nudge of spanCenter
        }
        List<Block> out = new ArrayList<>();
        for (int j = 0; j < def.span(); j++) {
            double d = first + j;
            out.add(center.clone().add(rx * d, 0, rz * d).getBlock());
        }
        return out;
    }

    static float wallYaw(BlockFace face, float fallback) {
        return switch (face) {
            case SOUTH -> 0f;
            case WEST -> 90f;
            case NORTH -> 180f;
            case EAST -> 270f;
            default -> fallback;
        };
    }

    /** Snaps the player's facing to the rotation step (rotation 4 = 90 degrees). */
    static float snap(float yaw, int steps) {
        float step = 360f / steps;
        float snapped = Math.round(yaw / step) * step;
        return ((snapped % 360f) + 360f) % 360f;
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
            hiss(box);
        }
    }

    static boolean isCreeperPlush(HarborId id) {
        return switch (id.toString()) {
            case "harbor:furniture/creeper_plushie", "harbor:furniture/large_creeper_plushie" ->
                    true;
            default -> false;
        };
    }

    private void hiss(Interaction box) {
        UUID key = box.getUniqueId();
        if (!hissing.add(key)) return;
        tasks.later(24, () -> hissing.remove(key));
        double height = box.getInteractionHeight();
        Location head = feet(box).add(0, height * .81, 0);
        box.getWorld().playSound(head, Sound.ENTITY_CREEPER_PRIMED, .65f, height > 1 ? 1f : 1.25f);
        for (int i = 0; i < 3; i++) {
            int burst = i;
            tasks.later(
                    1 + i * 3,
                    () -> {
                        if (!box.isValid()) return;
                        double radius = box.getInteractionWidth() * .62;
                        double phase = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                        for (int j = 0; j < 7; j++) {
                            double angle = phase + j * Math.PI * 2 / 7;
                            Location at =
                                    head.clone()
                                            .add(
                                                    radius * Math.cos(angle),
                                                    height
                                                            * (burst * .085
                                                                    + ThreadLocalRandom.current()
                                                                            .nextDouble(-.1, .11)),
                                                    radius * Math.sin(angle));
                            boolean smoke = (j + burst) % 3 == 0;
                            box.getWorld()
                                    .spawnParticle(
                                            smoke ? Particle.SMOKE : Particle.HAPPY_VILLAGER,
                                            at,
                                            1,
                                            0,
                                            0,
                                            0,
                                            smoke ? .012 : 0);
                        }
                    });
        }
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
                Placeholder.unparsed("name", def.map(FurnitureDef::name).orElse(id.toString())));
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
        List<Block> columns = def.map(d -> columns(base, d)).orElse(List.of(block));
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
        BlockData topData = def.map(FurnitureManager::topData).orElse(null);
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

    /**
     * Furniture whose barrier this block is: the hitbox standing in this block or up to three
     * blocks below whose solid cells reach it.
     */
    Optional<Interaction> boxOfBarrier(Block block) {
        if (block.getType() != Material.BARRIER) {
            return Optional.empty();
        }
        // Wide pieces (span, footprint) have barriers away from their hitbox's own block
        Location at = block.getLocation().add(0.5, 0.5, 0.5);
        for (Entity e :
                block.getWorld()
                        .getNearbyEntities(
                                at,
                                3.0,
                                4.5,
                                3.0,
                                e -> e instanceof Interaction && isFurniture(e))) {
            Interaction box = (Interaction) e;
            Optional<FurnitureDef> def = furnitureOf(box).flatMap(this::def);
            if (def.isEmpty()) {
                continue;
            }
            Location base = placedAt(box);
            int up = block.getY() - base.getBlockY();
            boolean legacy = BedLayout.legacy(box, def.get());
            if (up < 0 || up >= (legacy ? 2 : def.get().solidCells())) {
                continue;
            }
            for (Block column :
                    legacy
                            ? BedLayout.columns(base, def.get().span(), true)
                            : columns(base, def.get())) {
                if (column.getX() == block.getX() && column.getZ() == block.getZ()) {
                    return Optional.of(box);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Furniture whose top block (proposed) this block is: a hitbox one to four blocks below whose
     * top block sits exactly here. The hitbox is found by its box, which for a tall piece reaches
     * up into the blocks above its feet, so the height is counted from its feet, not from the block
     * it was found in.
     */
    Optional<Interaction> boxOfTop(Block block) {
        for (int i = 1; i <= 4; i++) {
            Optional<Interaction> box = hitboxIn(block.getRelative(BlockFace.DOWN, i));
            if (box.isPresent()) {
                Optional<FurnitureDef> def =
                        box.flatMap(FurnitureManager::furnitureOf).flatMap(this::def);
                BlockData data = def.map(FurnitureManager::topData).orElse(null);
                int cells = def.map(d -> Math.max(1, d.solidCells())).orElse(0);
                int up = block.getY() - feet(box.get()).getBlockY();
                return data != null && up == cells && block.getType() == data.getMaterial()
                        ? box
                        : Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** Hitbox of the furniture standing in this block. */
    private static Optional<Interaction> hitboxIn(Block block) {
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        return block
                .getWorld()
                .getNearbyEntities(
                        center,
                        OCCUPIED_RADIUS,
                        0.5,
                        OCCUPIED_RADIUS,
                        e -> e instanceof Interaction && isFurniture(e))
                .stream()
                .map(Interaction.class::cast)
                .findFirst();
    }

    Optional<FurnitureService.Placed> at(Location at) {
        if (at.getWorld() == null) {
            return Optional.empty();
        }
        return hitboxIn(at.getBlock()).flatMap(FurnitureManager::placed);
    }

    /** Furniture of a hitbox, model display or seat entity. */
    Optional<FurnitureService.Placed> of(Entity entity) {
        if (entity instanceof Interaction box && isFurniture(box)) {
            return placed(box);
        }
        String seatOf =
                entity.getPersistentDataContainer()
                        .get(FurnitureSeats.SEAT, PersistentDataType.STRING);
        if (seatOf != null) {
            return entity(seatOf)
                    .filter(Interaction.class::isInstance)
                    .flatMap(e -> placed((Interaction) e));
        }
        if (entity instanceof ItemDisplay && isFurniture(entity)) {
            String self = entity.getUniqueId().toString();
            return entity
                    .getWorld()
                    .getNearbyEntities(
                            feet(entity),
                            1,
                            4,
                            1,
                            e ->
                                    e instanceof Interaction
                                            && self.equals(
                                                    e.getPersistentDataContainer()
                                                            .get(
                                                                    DISPLAY,
                                                                    PersistentDataType.STRING)))
                    .stream()
                    .findFirst()
                    .flatMap(e -> placed((Interaction) e));
        }
        return Optional.empty();
    }

    List<FurnitureService.Placed> near(Location at, double radius) {
        World world = at.getWorld();
        if (world == null || !(radius > 0)) {
            return List.of();
        }
        List<FurnitureService.Placed> out = new ArrayList<>();
        for (Entity e :
                world.getNearbyEntities(
                        at,
                        radius,
                        radius,
                        radius,
                        e -> e instanceof Interaction && isFurniture(e))) {
            if (feet(e).distanceSquared(at) <= radius * radius) {
                placed((Interaction) e).ifPresent(out::add);
            }
        }
        return out;
    }

    List<FurnitureService.Placed> in(Chunk chunk) {
        List<FurnitureService.Placed> out = new ArrayList<>();
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Interaction box && isFurniture(box)) {
                placed(box).ifPresent(out::add);
            }
        }
        return out;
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

    private static Optional<FurnitureService.Placed> placed(Interaction box) {
        Optional<HarborId> id = furnitureOf(box);
        if (id.isEmpty() || !box.isValid()) {
            return Optional.empty();
        }
        String raw = box.getPersistentDataContainer().get(OWNER, PersistentDataType.STRING);
        UUID owner = null;
        if (raw != null) {
            try {
                owner = UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                // Invalid owner: treated as none
            }
        }
        return Optional.of(new FurnitureService.Placed(id.get(), placedAt(box), owner, box));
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
        livelyTask.cancel();
        lively.clear();
        seats.shutdown();
    }

    /** The model display's transformation from its definition: scale and model yaw. */
    private static Transformation modelTransform(FurnitureDef def) {
        float scale = (float) def.scale();
        return new Transformation(
                // The display faces away from the placer. Local +Z points into the wall.
                new Vector3f(0f, 0f, (float) def.wallOffset()),
                new AxisAngle4f((float) Math.toRadians(def.yaw()), 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    /**
     * Brings loaded furniture models in line with their definition's glow, scale and model yaw
     * (placed before they were set, or changed since). Runs on chunk entity load and once at
     * startup.
     */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        event.getEntities().forEach(this::syncGlow);
    }

    /** {@link #onEntitiesLoad} for entities already loaded when the plugin enables. */
    public void syncLoaded() {
        for (World world : Bukkit.getWorlds()) {
            world.getEntitiesByClass(ItemDisplay.class).forEach(this::syncGlow);
        }
    }

    private void syncGlow(Entity entity) {
        if (!(entity instanceof ItemDisplay display) || !isFurniture(display)) {
            return;
        }
        Optional<FurnitureDef> def = furnitureOf(display).flatMap(this::def);
        def.map(FurnitureManager::modelTransform)
                .filter(t -> !t.equals(display.getTransformation()))
                .ifPresent(display::setTransformation);
        if (def.filter(FurnitureManager::lively).isPresent()) {
            lively.add(display);
        }
        boolean glow = def.map(FurnitureDef::glow).orElse(false);
        if (glow) {
            if (!GLOW.equals(display.getBrightness())) {
                display.setBrightness(GLOW);
            }
        } else if (GLOW.equals(display.getBrightness())) {
            display.setBrightness(null);
        }
    }

    /** Whether the piece moves or sparkles (proposed), so its model is kept in {@link #lively}. */
    private static boolean lively(FurnitureDef def) {
        return def.particle() != null || def.spin() != 0 || def.bob() > 0;
    }

    /**
     * Moves and sparkles the loaded lively pieces (proposed): spinning and floating models get
     * their next pose, interpolated by the client over {@link #MOTION_PERIOD} ticks, and every
     * {@link #PARTICLE_EVERY} updates a particle or two rise on a ring just outside the hitbox.
     */
    private void animate() {
        int tick = livelyTicks++;
        boolean puff = tick % PARTICLE_EVERY == 0;
        double now = Bukkit.getCurrentTick() + MOTION_PERIOD;
        lively.removeIf(
                display -> {
                    if (!display.isValid()) {
                        return true;
                    }
                    FurnitureDef def = furnitureOf(display).flatMap(this::def).orElse(null);
                    if (def == null || !lively(def)) {
                        return true;
                    }
                    if (display.getTrackedBy().isEmpty()) {
                        return false; // nobody sees it
                    }
                    if (def.spin() != 0 || def.bob() > 0) {
                        display.setInterpolationDelay(0);
                        display.setInterpolationDuration(MOTION_PERIOD);
                        display.setTransformation(motionTransform(def, now, bobPhase(display)));
                    }
                    if (puff && def.particle() != null) {
                        Particle particle = particle(def.particle());
                        if (particle != null
                                && particleDue(tick, particle == Particle.TINTED_LEAVES)) {
                            sparkle(display, def, particle);
                        }
                    }
                    return false;
                });
    }

    /**
     * Where in its float a piece starts (0~1, proposed), from its model's id: every placed piece
     * floats on its own beat, so neighbours never rise and fall together.
     */
    private static double bobPhase(ItemDisplay display) {
        return Math.floorMod(display.getUniqueId().hashCode(), 1000) / 1000.0;
    }

    /** {@link #modelTransform} turned by the spin and lifted by the float at this tick. */
    private static Transformation motionTransform(FurnitureDef def, double tick, double phase) {
        double turn = def.spin() == 0 ? 0 : tick / (def.spin() * 20.0);
        float angle = (float) (Math.toRadians(def.yaw()) + (turn - Math.floor(turn)) * Math.PI * 2);
        float lift =
                (float)
                        (def.bob()
                                * (1
                                        - Math.cos(
                                                (tick / (def.bobSeconds() * 20.0) + phase)
                                                        * Math.PI
                                                        * 2))
                                / 2);
        float scale = (float) def.scale();
        return new Transformation(
                new Vector3f(0f, lift, 0f),
                new AxisAngle4f(angle, 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    /** Long-lived leaves use one in three of the normal emission periods. */
    static boolean particleDue(int tick, boolean leaves) {
        return tick % (leaves ? 3 * PARTICLE_EVERY : PARTICLE_EVERY) == 0;
    }

    /** A particle or two on a ring just outside the hitbox, from the floor to the top. */
    private static void sparkle(ItemDisplay display, FurnitureDef def, Particle particle) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Location model = display.getLocation();
        double floor = model.getY() - def.offsetY();
        int puffs = random.nextInt(3) == 0 ? 2 : 1;
        for (int i = 0; i < puffs; i++) {
            double angle = random.nextDouble(Math.PI * 2);
            double radius = def.width() / 2 * random.nextDouble(0.85, 1.3);
            model.getWorld()
                    .spawnParticle(
                            particle,
                            model.getX() + Math.cos(angle) * radius,
                            floor + random.nextDouble(0.2, def.height()),
                            model.getZ() + Math.sin(angle) * radius,
                            1,
                            0,
                            0,
                            0,
                            0.005,
                            particle == Particle.TINTED_LEAVES ? LEAF_GREEN : null);
        }
    }

    /** Only accept particles whose required data is supplied by sparkle. */
    private static @Nullable Particle particle(String key) {
        NamespacedKey nk = NamespacedKey.fromString(key);
        Particle particle = nk == null ? null : Registry.PARTICLE_TYPE.get(nk);
        return particle != null
                        && (particle == Particle.TINTED_LEAVES
                                || particle.getDataType() == Void.class)
                ? particle
                : null;
    }

    // ------------------------------------------------------------------ Helpers

    private static boolean isFurniture(Entity e) {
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

    private static Optional<Entity> entity(@Nullable String uuid) {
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

    private static Location feet(Entity entity) {
        return Objects.requireNonNull(entity.getLocation());
    }
}
