package wiki.creeper.harbor.world.islet;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Four pre-generated chunks per slot. Never request terrain generation or synchronous disk reads.
 */
final class IslandTerrain {
    private final WorldKit kit;
    private final NamespacedKey key;

    IslandTerrain(WorldKit kit) {
        this.kit = kit;
        key = kit.key("islet_v1");
    }

    static boolean clearOfLandmarks(Island a, WorldIndex.Entry entry) {
        var ext = entry.ext();
        java.util.function.Predicate<RegionExt.Point> near = p -> a.near(p.x(), p.z(), 36);
        var spawn = ext.spawn();
        return (spawn == null || !near.test(spawn))
                && entry.def().trapZone().stream().noneMatch(p -> a.near(p.x(), p.z(), 24))
                && ext.stations().stream().noneMatch(p -> near.test(p.at()))
                && ext.docks().stream().noneMatch(p -> near.test(p.at()))
                && ext.treasureSites().stream().noneMatch(p -> near.test(p.at()))
                && ext.hiddenSpots().stream().noneMatch(p -> near.test(p.at()))
                && ext.spotCandidates().stream().noneMatch(near)
                && ext.airPockets().stream().noneMatch(near);
    }

    void load(World w, Island a, Consumer<List<Chunk>> done) {
        load(w, a, 2, done);
    }

    /** A cold read can return a partial footprint before its neighbors finish loading. */
    private void load(World w, Island a, int retries, Consumer<List<Chunk>> done) {
        var held = new ArrayList<Chunk>();
        var jobs = new ArrayList<CompletableFuture<Void>>();
        var ready = new ArrayList<Chunk>();
        for (int dx = -1; dx <= 0; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                jobs.add(
                        w.getChunkAtAsync((a.x() >> 4) + dx, (a.z() >> 4) + dz, false)
                                .thenAcceptAsync(
                                        chunk -> {
                                            if (!kit.plugin().isEnabled()
                                                    || chunk == null
                                                    || !chunk.isLoaded()) return;
                                            if (chunk.addPluginChunkTicket(kit.plugin()))
                                                held.add(chunk);
                                            ready.add(chunk);
                                        },
                                        kit.tasks().main()));
            }
        }
        var _ =
                CompletableFuture.allOf(jobs.toArray(CompletableFuture<?>[]::new))
                        .whenCompleteAsync(
                                (_, err) -> {
                                    for (var chunk : held)
                                        chunk.removePluginChunkTicket(kit.plugin());
                                    if (!kit.plugin().isEnabled()) return;
                                    if (err != null) {
                                        kit.log().warn("Island chunk load failed", err);
                                        done.accept(List.of());
                                    } else if (ready.size() != 4 && retries > 0) {
                                        var _ =
                                                kit.tasks()
                                                        .later(
                                                                2,
                                                                () ->
                                                                        load(
                                                                                w,
                                                                                a,
                                                                                retries - 1,
                                                                                done));
                                    } else {
                                        done.accept(ready);
                                    }
                                },
                                kit.tasks().main());
    }

    static boolean occupied(World w, Island a) {
        return !w.getNearbyEntities(
                        new BoundingBox(a.x() - 16, 26, a.z() - 16, a.x() + 16, 44, a.z() + 16),
                        e ->
                                e instanceof Player
                                        || e instanceof Vehicle
                                        || e instanceof Display
                                        || e instanceof Interaction
                                        || e instanceof Hanging
                                        || e instanceof ArmorStand
                                        || e instanceof FishHook
                                        || (e instanceof LivingEntity
                                                && (!(e instanceof WaterMob)
                                                        || e.getBoundingBox().getMaxY() >= 28)))
                .isEmpty();
    }

    static boolean base(Block b) {
        if (b.getY() != IslandPlan.SEA) return b.getType() == Material.AIR;
        return b.getType() == Material.WATER
                && b.getBlockData() instanceof Levelled water
                && water.getLevel() == 0;
    }

    static Block block(World w, Island a, IslandPlan.Cell c) {
        return w.getBlockAt(a.x() + c.x(), IslandPlan.SEA + c.y(), a.z() + c.z());
    }

    private @Nullable String marker(Chunk c) {
        return c.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    boolean survey(World w, Island a, List<Chunk> chunks, boolean resume) {
        if (chunks.size() != 4 || chunks.stream().anyMatch(c -> !c.isLoaded())) return false;
        if (!resume && occupied(w, a)) return false;
        for (var c : chunks) {
            String data = marker(c);
            if (data != null) {
                if (!resume || !data.startsWith(a.seed() + ";")) return false;
                continue;
            }
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) {
                    if (!base(c.getBlock(x, IslandPlan.SEA, z))) return false;
                    // A ship, pier or flying build may overhang the water.
                    if (w.getHighestBlockYAt(
                                    c.getX() * 16 + x, c.getZ() * 16 + z, HeightMap.WORLD_SURFACE)
                            != IslandPlan.SEA) return false;
                }
        }
        return true;
    }

    /** The chunk and its undo log save together, even if only part of a batch reaches disk. */
    void raise(
            World w,
            Island a,
            IslandPlan plan,
            List<Chunk> chunks,
            boolean resume,
            Consumer<Boolean> done) {
        if (!survey(w, a, chunks, resume)) {
            done.accept(false);
            return;
        }
        var queue = new ArrayDeque<Map.Entry<IslandPlan.Cell, String>>();
        for (var e : plan.blocks.entrySet()) {
            Block b = block(w, a, e.getKey());
            if (base(b)) queue.add(e);
            else if (!resume
                    || b.getType() != Material.valueOf(e.getValue())
                    || marker(b.getChunk()) == null) {
                done.accept(false);
                return;
            }
        }
        // Paper releases an async load ticket on the next tick, even when no player is watching.
        // Only release tickets installed by this operation. A passing airship may already hold one.
        List<Chunk> held = new ArrayList<>();
        Consumer<Boolean> finish =
                ok -> {
                    for (Chunk c : held) c.removePluginChunkTicket(kit.plugin());
                    done.accept(ok);
                };
        try {
            for (Chunk c : chunks) {
                if (c.addPluginChunkTicket(kit.plugin())) held.add(c);
                c.getPersistentDataContainer()
                        .set(
                                key,
                                PersistentDataType.STRING,
                                Footprint.encode(a, plan, c.getX(), c.getZ()));
            }
        } catch (RuntimeException ex) {
            kit.log().error("Island chunk reservation failed in slot {}", a.slot(), ex);
            finish.accept(false);
            return;
        }
        pour(w, a, chunks, queue, finish);
    }

    private void pour(
            World w,
            Island a,
            List<Chunk> chunks,
            Deque<Map.Entry<IslandPlan.Cell, String>> queue,
            Consumer<Boolean> done) {
        try {
            if (chunks.stream().anyMatch(c -> !c.isLoaded())) {
                kit.log()
                        .warn(
                                "Island slot {} lost a chunk before construction completed",
                                a.slot());
                done.accept(false);
                return;
            }
            if (!queue.isEmpty() && occupied(w, a)) {
                kit.log()
                        .info(
                                "Island slot {} cancelled after a nearby entity entered the site",
                                a.slot());
                done.accept(false);
                return;
            }
            int budget = 128;
            while (!queue.isEmpty() && budget-- > 0) {
                var e = queue.remove();
                var b = block(w, a, e.getKey());
                if (!base(b)) {
                    kit.log()
                            .info(
                                    "Island slot {} cancelled because {} changed to {}",
                                    a.slot(),
                                    e.getKey(),
                                    b.getType());
                    done.accept(false);
                    return;
                }
                var data = Material.valueOf(e.getValue()).createBlockData();
                if (data instanceof Leaves leaves) leaves.setPersistent(true);
                b.setBlockData(data, false);
            }
        } catch (RuntimeException ex) {
            kit.log().error("Island placement failed in slot {}", a.slot(), ex);
            done.accept(false);
            return;
        }
        if (queue.isEmpty()) {
            done.accept(true);
            return;
        }
        var _ = kit.tasks().later(1, () -> pour(w, a, chunks, queue, done));
    }

    /** Never erase foreign replacements. Only the untouched source layer and air were borrowed. */
    @Nullable Long owner(Chunk c) {
        String data = marker(c);
        if (data == null) return null;
        return Footprint.owner(data);
    }

    int restore(Island a, Chunk c) {
        return undo(a.seed(), c);
    }

    int undo(long seed, Chunk c) {
        String data = marker(c);
        if (data == null || !data.startsWith(seed + ";")) return 0;
        int restored = 0;
        for (var edit : Footprint.reverse(seed, data)) {
            var b = c.getBlock(edit.x(), IslandPlan.SEA + edit.y(), edit.z());
            if (!edit.owns(b.getType().name())) continue;
            b.setType(Material.valueOf(edit.original()), false);
            restored++;
        }
        c.getPersistentDataContainer().remove(key);
        return restored;
    }
}
