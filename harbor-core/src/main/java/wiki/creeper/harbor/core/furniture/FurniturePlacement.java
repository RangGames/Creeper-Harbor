package wiki.creeper.harbor.core.furniture;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.pack.FurnitureTint;
import wiki.creeper.harbor.core.api.FurnitureService.PlaceResult;
import wiki.creeper.harbor.core.api.event.FurniturePlaceEvent;

/** Compute and validate the entire footprint before placing any part of a piece. */
final class FurniturePlacement {
    private final FurnitureManager furniture;
    private final FurnitureVisuals visuals;

    FurniturePlacement(FurnitureManager furniture, FurnitureVisuals visuals) {
        this.furniture = furniture;
        this.visuals = visuals;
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
                        ? center.getBlock().getRelative(BlockFace.UP, def.solidCells())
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
            if (FurnitureLookup.hitboxIn(column).isPresent()) {
                return PlaceResult.OCCUPIED;
            }
        }
        ItemStack stored = hand != null ? hand.clone() : furniture.item(def);
        stored.setAmount(1);
        if (actor != null) {
            for (Block checked : needed) {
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
        ItemStack look = furniture.look(def);
        if (FurnitureTint.supports(def.model())) {
            var dye = stored.getData(DataComponentTypes.DYED_COLOR);
            if (dye != null) look.setData(DataComponentTypes.DYED_COLOR, dye);
        }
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
                                e.setBrightness(FurnitureVisuals.GLOW);
                            }
                            if (scale != 1f || modelYaw != 0f || def.wallOffset() > 0) {
                                // Model yaw (proposed): turns the model within the piece, for
                                // models drawn facing sideways
                                e.setTransformation(FurnitureVisuals.modelTransform(def, yaw));
                            }
                            e.getPersistentDataContainer()
                                    .set(FurnitureManager.ID, PersistentDataType.STRING, id);
                        });
        visuals.track(display, def);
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
                    pdc.set(FurnitureManager.ID, PersistentDataType.STRING, id);
                    pdc.set(FurnitureManager.YAW, PersistentDataType.FLOAT, yaw);
                    pdc.set(
                            FurnitureManager.DISPLAY,
                            PersistentDataType.STRING,
                            display.getUniqueId().toString());
                    pdc.set(FurnitureManager.ITEM, PersistentDataType.BYTE_ARRAY, bytes);
                    if (ownerId != null) {
                        pdc.set(FurnitureManager.OWNER, PersistentDataType.STRING, ownerId);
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
        double yaw = Math.toRadians(base.getYaw());
        // Preserve the original axis-aligned placement, including the even-span nudge.
        if (base.getYaw() % 90 == 0) {
            if (solid && shift % 1.0 != 0) shift -= 0.01;
            return base.clone()
                    .add(Math.round(Math.cos(yaw)) * shift, 0, Math.round(Math.sin(yaw)) * shift);
        }
        // A diagonal model and its seats are still one block apart per unit of span.
        return base.clone().add(Math.cos(yaw) * shift, 0, Math.sin(yaw) * shift);
    }

    /** All consumers use the persisted centre and facing, including after a chunk reload. */
    static List<Block> columns(Location center, FurnitureDef def) {
        return positions(center, def).stream().map(Location::getBlock).toList();
    }

    static List<Location> positions(Location center, FurnitureDef def) {
        if (def.lie() != null && def.solid()) {
            return BedLayout.positions(center, def.span(), false);
        }
        if (def.footprint() > 1) {
            // Explicit square footprints are world-aligned, including pre-existing balloons.
            int r = def.footprint() / 2;
            List<Location> square = new ArrayList<>();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    square.add(center.clone().add(dx, 0, dz));
                }
            }
            return square;
        }
        if (def.span() == 1) return List.of(center);
        if (center.getYaw() % 90 != 0) return diagonal(center, def.span(), 1);
        double yaw = Math.toRadians(center.getYaw());
        double rx = Math.round(Math.cos(yaw));
        double rz = Math.round(Math.sin(yaw));
        double first = -def.spanShift();
        if (def.solid() && def.spanShift() % 1.0 != 0) first += 0.01;
        List<Location> out = new ArrayList<>();
        for (int j = 0; j < def.span(); j++) {
            double d = first + j;
            out.add(center.clone().add(rx * d, 0, rz * d));
        }
        return out;
    }

    /**
     * Test block centres in the piece's own axes. Rounding each rotated step separately would
     * stretch long spans or leave checkerboard gaps in double beds.
     */
    static List<Location> diagonal(Location center, int span, int depth) {
        double yaw = Math.toRadians(center.getYaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        int radius = (int) Math.ceil(Math.hypot(span, depth) / 2);
        List<Location> cells = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double x = center.getBlockX() + dx + .5;
                double z = center.getBlockZ() + dz + .5;
                double u = x - center.getX(), v = z - center.getZ();
                if (Math.abs(u * cos + v * sin) < span * .5
                        && Math.abs(v * cos - u * sin) < depth * .5) {
                    Location cell = center.clone();
                    cell.setX(x);
                    cell.setZ(z);
                    cells.add(cell);
                }
            }
        }
        return cells;
    }

    /** A shelf can point straight out or toward either adjacent diagonal, never into its wall. */
    static float shelfYaw(BlockFace face, float facing, int steps) {
        float wall = wallYaw(face, facing);
        float snapped = snap(facing, steps);
        float delta = Math.abs(Location.normalizeYaw(snapped - wall));
        return delta <= 45 ? snapped : wall;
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

    /** Snaps the facing to a rotation step. */
    static float snap(float yaw, int steps) {
        float step = 360f / steps;
        float snapped = Math.round(yaw / step) * step;
        return ((snapped % 360f) + 360f) % 360f;
    }
}
