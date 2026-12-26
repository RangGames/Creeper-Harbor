package wiki.creeper.harbor.collection.aquarium;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Player;
import org.bukkit.structure.Structure;
import org.bukkit.structure.StructureManager;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.content.Point;
import wiki.creeper.harbor.collection.service.Locs;
import wiki.creeper.harbor.core.task.Tasks;

/** Coalesces reloads. Only the current snapshot may modify the world. */
final class AquariumStructures {
    private record Target(UUID world, String key, Point origin) {}

    private final Tasks tasks;
    private final Logger log;
    private final Set<String> failures = new HashSet<>();
    private @Nullable Target applied;
    private @Nullable Target pending;
    private long generation;

    AquariumStructures(Tasks tasks, Logger log) {
        this.tasks = tasks;
        this.log = log;
    }

    void invalidate() {
        generation++;
        pending = null;
    }

    void ensure(World world, AquariumRules rules, int stage) {
        Point origin = rules.display().structureOrigin();
        String key = rules.structureFor(stage).orElse(null);
        if (origin == null || key == null) {
            invalidate();
            return;
        }
        Target target = new Target(world.getUID(), key, origin);
        if (target.equals(pending)) return;
        invalidate();
        if (target.equals(applied)) return;
        NamespacedKey name = NamespacedKey.fromString(key);
        if (name == null) {
            if (failures.add(key)) log.warn("수족관 구조물 키 형식이 틀렸습니다: {}", key);
            return;
        }
        StructureManager manager = Bukkit.getStructureManager();
        File file = manager.getStructureFile(name);
        pending = target;
        long request = generation;
        var _ =
                CompletableFuture.supplyAsync(() -> read(manager, file), tasks.virtual())
                        .thenComposeAsync(
                                structure -> {
                                    if (request != generation || structure == null) {
                                        return CompletableFuture.<Structure>completedFuture(null);
                                    }
                                    return chunks(
                                                    world,
                                                    origin,
                                                    structure,
                                                    rules.display().entrance())
                                            .thenApply(ignored -> structure);
                                },
                                tasks.main())
                        .whenCompleteAsync(
                                (structure, error) -> {
                                    // Check the generation: even a retry of the same stage is a
                                    // new request.
                                    if (request != generation) return;
                                    pending = null;
                                    if (!world.equals(Bukkit.getWorld(target.world()))) return;
                                    if (error != null || structure == null) {
                                        if (failures.add(key))
                                            log.warn("수족관 구조물을 불러오지 못했습니다: {}", key, error);
                                        return;
                                    }
                                    try {
                                        if (!matches(world, origin, structure)) {
                                            if (!evacuate(world, rules.display())) {
                                                if (failures.add(key))
                                                    log.warn("수족관 입구로 이동하지 못해 증축을 미뤘습니다: {}", key);
                                                return;
                                            }
                                            structure.place(
                                                    new Location(
                                                            world,
                                                            origin.x(),
                                                            origin.y(),
                                                            origin.z()),
                                                    false,
                                                    StructureRotation.NONE,
                                                    Mirror.NONE,
                                                    0,
                                                    1f,
                                                    new Random());
                                            log.info("수족관 구조물 설치 {} (단계 {})", key, stage);
                                        } else {
                                            log.info("수족관 구조물 일치 {} (단계 {})", key, stage);
                                        }
                                        applied = target;
                                        failures.remove(key);
                                    } catch (RuntimeException e) {
                                        if (failures.add(key))
                                            log.error("수족관 구조물을 설치하지 못했습니다: {}", key, e);
                                    }
                                },
                                tasks.main());
    }

    private static @Nullable Structure read(StructureManager manager, File file) {
        if (!file.isFile()) return null;
        try {
            return manager.loadStructure(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static CompletableFuture<Void> chunks(
            World world, Point origin, Structure structure, @Nullable Point entrance) {
        var size = structure.getSize();
        int x = Location.locToBlock(origin.x()), z = Location.locToBlock(origin.z());
        List<CompletableFuture<?>> chunks = new ArrayList<>();
        for (int cx = x >> 4; cx <= (x + size.getBlockX() - 1) >> 4; cx++) {
            for (int cz = z >> 4; cz <= (z + size.getBlockZ() - 1) >> 4; cz++) {
                chunks.add(world.getChunkAtAsync(cx, cz));
            }
        }
        if (entrance != null) {
            chunks.add(
                    world.getChunkAtAsync(
                            Location.locToBlock(entrance.x()) >> 4,
                            Location.locToBlock(entrance.z()) >> 4));
        }
        return CompletableFuture.allOf(chunks.toArray(CompletableFuture<?>[]::new));
    }

    /**
     * Check the saved template footprint once, so reconnects and restarts do not evict visitors.
     */
    private static boolean matches(World world, Point origin, Structure structure) {
        if (structure.getPaletteCount() == 0)
            throw new IllegalArgumentException("Empty aquarium template");
        int x = Location.locToBlock(origin.x()),
                y = Location.locToBlock(origin.y()),
                z = Location.locToBlock(origin.z());
        var blocks = structure.getPalettes().getFirst().getBlocks();
        if (blocks.isEmpty()) throw new IllegalArgumentException("Empty aquarium palette");
        for (var block : blocks) {
            Material actual =
                    world.getBlockAt(x + block.getX(), y + block.getY(), z + block.getZ())
                            .getType();
            if (!matchesBlock(block.getType(), actual)) return false;
        }
        return true;
    }

    // The deep hall's four water blocks above the vent become bubble columns after a tick.
    // Treat that as normal, but never accept water in place of a missing wall or decoration.
    static boolean matchesBlock(Material expected, Material actual) {
        return expected == actual || (expected == Material.WATER && TankWater.swimmable(actual));
    }

    /**
     * All destination chunks are already loaded. A cancelled or redirected teleport postpones
     * placement.
     */
    private static boolean evacuate(World world, AquariumRules.Display d) {
        if (d.structureBox().isEmpty()) return true;
        for (Player player : List.copyOf(world.getPlayers())) {
            Location here = Locs.of(player);
            if (!d.structureBox().contains(here.getX(), here.getY(), here.getZ())) continue;
            Point to = d.entrance();
            if (to == null) return false;
            Location destination =
                    new Location(world, to.x(), to.y(), to.z(), here.getYaw(), here.getPitch());
            var feet = destination.getBlock();
            if (!feet.isPassable()
                    || !feet.getRelative(0, 1, 0).isPassable()
                    || !feet.getRelative(0, -1, 0).getType().isSolid()
                    || !player.teleport(destination)) return false;
            Location actual = Locs.of(player);
            if (world.equals(actual.getWorld())
                    && d.structureBox().contains(actual.getX(), actual.getY(), actual.getZ()))
                return false;
        }
        return true;
    }
}
