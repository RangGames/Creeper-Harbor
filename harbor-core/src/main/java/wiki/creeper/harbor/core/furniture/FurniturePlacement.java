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
                                e.setTransformation(FurnitureVisuals.modelTransform(def));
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
}
