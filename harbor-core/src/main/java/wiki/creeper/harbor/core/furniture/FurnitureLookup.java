package wiki.creeper.harbor.core.furniture;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.FurnitureService;

/** Locate a saved piece by its cells, hitbox, seat or display. */
final class FurnitureLookup {
    private final FurnitureManager furniture;

    FurnitureLookup(FurnitureManager furniture) {
        this.furniture = furniture;
    }

    /** Radius checked for other furniture in the same block. */
    private static final double OCCUPIED_RADIUS = 0.45;

    /**
     * Furniture whose barrier this block is: the hitbox standing in this block or up to six blocks
     * below whose solid cells reach it.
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
                                7.5,
                                3.0,
                                e -> e instanceof Interaction && FurnitureManager.isFurniture(e))) {
            Interaction box = (Interaction) e;
            Optional<FurnitureDef> def = FurnitureManager.furnitureOf(box).flatMap(furniture::def);
            if (def.isEmpty()) {
                continue;
            }
            Location base = FurnitureManager.placedAt(box);
            int up = block.getY() - base.getBlockY();
            boolean legacy = BedLayout.legacy(box, def.get());
            if (up < 0 || up >= (legacy ? 2 : def.get().solidCells())) {
                continue;
            }
            for (Block column :
                    legacy
                            ? BedLayout.columns(base, def.get().span(), true)
                            : FurniturePlacement.columns(base, def.get())) {
                if (column.getX() == block.getX() && column.getZ() == block.getZ()) {
                    return Optional.of(box);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Furniture whose top block (proposed) this block is: a hitbox one to seven blocks below whose
     * top block sits exactly here. The hitbox is found by its box, which for a tall piece reaches
     * up into the blocks above its feet, so the height is counted from its feet, not from the block
     * it was found in.
     */
    Optional<Interaction> boxOfTop(Block block) {
        for (int i = 1; i <= 7; i++) {
            Optional<Interaction> box = hitboxIn(block.getRelative(BlockFace.DOWN, i));
            if (box.isPresent()) {
                Optional<FurnitureDef> def =
                        box.flatMap(FurnitureManager::furnitureOf).flatMap(furniture::def);
                BlockData data = def.map(FurniturePlacement::topData).orElse(null);
                int cells = def.map(d -> Math.max(1, d.solidCells())).orElse(0);
                int up = block.getY() - FurnitureManager.feet(box.get()).getBlockY();
                return data != null && up == cells && block.getType() == data.getMaterial()
                        ? box
                        : Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** Hitbox of the furniture standing in this block. */
    static Optional<Interaction> hitboxIn(Block block) {
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        return block
                .getWorld()
                .getNearbyEntities(
                        center,
                        OCCUPIED_RADIUS,
                        0.5,
                        OCCUPIED_RADIUS,
                        e -> e instanceof Interaction && FurnitureManager.isFurniture(e))
                .stream()
                .map(Interaction.class::cast)
                .findFirst();
    }

    Optional<FurnitureService.Placed> at(Location at) {
        if (at.getWorld() == null) {
            return Optional.empty();
        }
        Block block = at.getBlock();
        // Prefer the owner of an actual barrier over a nearby wide interaction box.
        return boxOfBarrier(block).or(() -> hitboxIn(block)).flatMap(FurnitureLookup::placed);
    }

    /** Furniture of a hitbox, model display or seat entity. */
    Optional<FurnitureService.Placed> of(Entity entity) {
        if (entity instanceof Interaction box && FurnitureManager.isFurniture(box)) {
            return placed(box);
        }
        String seatOf =
                entity.getPersistentDataContainer()
                        .get(FurnitureSeats.SEAT, PersistentDataType.STRING);
        if (seatOf != null) {
            return FurnitureManager.entity(seatOf)
                    .filter(Interaction.class::isInstance)
                    .flatMap(e -> placed((Interaction) e));
        }
        if (entity instanceof ItemDisplay && FurnitureManager.isFurniture(entity)) {
            String self = entity.getUniqueId().toString();
            return entity
                    .getWorld()
                    .getNearbyEntities(
                            FurnitureManager.feet(entity),
                            1,
                            4,
                            1,
                            e ->
                                    e instanceof Interaction
                                            && self.equals(
                                                    e.getPersistentDataContainer()
                                                            .get(
                                                                    FurnitureManager.DISPLAY,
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
                        e -> e instanceof Interaction && FurnitureManager.isFurniture(e))) {
            if (FurnitureManager.feet(e).distanceSquared(at) <= radius * radius) {
                placed((Interaction) e).ifPresent(out::add);
            }
        }
        return out;
    }

    List<FurnitureService.Placed> in(Chunk chunk) {
        List<FurnitureService.Placed> out = new ArrayList<>();
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Interaction box && FurnitureManager.isFurniture(box)) {
                placed(box).ifPresent(out::add);
            }
        }
        return out;
    }

    private static Optional<FurnitureService.Placed> placed(Interaction box) {
        Optional<HarborId> id = FurnitureManager.furnitureOf(box);
        if (id.isEmpty() || !box.isValid()) {
            return Optional.empty();
        }
        String raw =
                box.getPersistentDataContainer()
                        .get(FurnitureManager.OWNER, PersistentDataType.STRING);
        UUID owner = null;
        if (raw != null) {
            try {
                owner = UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                // Invalid owner: treated as none
            }
        }
        return Optional.of(
                new FurnitureService.Placed(id.get(), FurnitureManager.placedAt(box), owner, box));
    }
}
