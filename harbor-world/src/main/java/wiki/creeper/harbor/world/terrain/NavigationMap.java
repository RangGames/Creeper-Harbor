package wiki.creeper.harbor.world.terrain;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.Levelled;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;

/**
 * Optional one-time upgrade of the original harbor seabed. Only the reviewed plan is accepted. An
 * ordinary boot never generates chunks. All reads, ticketing and edits go through Paper.
 */
public final class NavigationMap {
    static final String DIGEST = "316092281a1a1c7db9fc190cfdef75fbe6c59da7adb03ac9f950cec0aee0eb8d";

    private record Edit(int x, int y, int z, Material from, Material to) {}

    private record Section(int x, int z, List<Edit> edits) {}

    private static final class Work {
        final Section section;
        final Chunk chunk;
        final boolean held;
        int cursor;

        Work(Section section, Chunk chunk, boolean held) {
            this.section = section;
            this.chunk = chunk;
            this.held = held;
        }
    }

    private final WorldKit kit;
    private final World world;
    private final Deque<Section> pending;
    private final Deque<Work> active = new ArrayDeque<>();
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private int loading;
    private int completed;
    private int changed;
    private int unchanged;
    private int conflicts;
    private int ticks;
    private final BukkitTask task;

    private NavigationMap(WorldKit kit, World world, Deque<Section> pending) {
        this.kit = kit;
        this.world = world;
        this.pending = pending;
        this.task = kit.tasks().timer(1, 1, this::tick);
        kit.log().info("Navigation map preflight OK: {} chunks", pending.size());
    }

    public static CompletableFuture<Void> install(WorldKit kit) {
        Path file = kit.plugin().getDataFolder().toPath().resolve("navigation.pending");
        return kit.tasks()
                .supplyAsync(() -> read(file))
                .thenComposeAsync(
                        plan -> {
                            if (plan.isEmpty()) return CompletableFuture.completedFuture(null);
                            World world = Bukkit.getWorld("harbor_main");
                            if (world == null || world.getEnvironment() != World.Environment.NORMAL)
                                return CompletableFuture.failedFuture(
                                        new IllegalStateException("Wrong navigation world"));
                            var job = new NavigationMap(kit, world, plan);
                            return job.done.thenRunAsync(
                                    () -> {
                                        try {
                                            Files.move(
                                                    file,
                                                    file.resolveSibling("navigation.applied"));
                                        } catch (IOException error) {
                                            throw new UncheckedIOException(error);
                                        }
                                        kit.log()
                                                .info(
                                                        "Navigation map applied: {} chunks, {} changed, {} already matched",
                                                        job.completed,
                                                        job.changed,
                                                        job.unchanged);
                                    },
                                    kit.tasks().virtual());
                        },
                        kit.tasks().main());
    }

    private static Deque<Section> read(Path file) {
        var plan = new ArrayDeque<Section>();
        if (!Files.isRegularFile(file)) return plan;
        try {
            if (Files.size(file) > 1024 * 1024) throw new IOException("Unexpected map size");
            byte[] bytes = Files.readAllBytes(file);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            if (!DIGEST.equals(HexFormat.of().formatHex(hash)))
                throw new IOException("Unrecognized navigation plan");
            try (var input =
                    new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
                if (input.readInt() != 0x4e415631)
                    throw new IOException("Invalid navigation header");
                Material[] palette = new Material[input.readInt()];
                int count = input.readInt();
                int remaining = input.readInt();
                for (int i = 0; i < palette.length; i++)
                    palette[i] = Material.valueOf(input.readUTF());
                for (int i = 0; i < count; i++) {
                    int x = input.readShort();
                    int z = input.readShort();
                    int n = input.readUnsignedShort();
                    remaining -= n;
                    List<Edit> edits = new ArrayList<>(n);
                    for (int j = 0; j < n; j++) {
                        int pos = input.readUnsignedByte();
                        edits.add(
                                new Edit(
                                        pos >> 4,
                                        input.readByte(),
                                        pos & 15,
                                        palette[input.readUnsignedByte()],
                                        palette[input.readUnsignedByte()]));
                    }
                    plan.add(new Section(x, z, edits));
                }
                if (remaining != 0 || input.read() != -1)
                    throw new IOException("Invalid navigation block count");
            }
            return plan;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void tick() {
        try {
            if (Bukkit.getAverageTickTime() > 47 && ++ticks % 5 != 0) return;
            int budget = 256;
            long start = System.nanoTime();
            while (budget > 0 && !active.isEmpty() && System.nanoTime() - start < 2000000L) {
                var work = active.getFirst();
                var edits = work.section.edits();
                if (work.cursor == 0 && !edits.isEmpty() && !safe(work)) {
                    conflicts++;
                    kit.log()
                            .error(
                                    "Navigation map preserved a changed or occupied chunk {},{}",
                                    work.section.x(),
                                    work.section.z());
                    release(active.removeFirst());
                    continue;
                }
                while (work.cursor < edits.size() && budget > 0) {
                    Edit e = edits.get(work.cursor++);
                    var block = work.chunk.getBlock(e.x(), e.y(), e.z());
                    if (block.getType() == e.to()) unchanged++;
                    else if (block.getType() == e.from()) {
                        block.setType(e.to(), false);
                        changed++;
                    } else conflicts++;
                    budget--;
                }
                if (work.cursor == edits.size()) {
                    release(active.removeFirst());
                    if (++completed % 1000 == 0)
                        kit.log().info("Navigation map {} chunks ready", completed);
                }
            }
            for (int n = 0; n < 4 && active.size() + loading < 12 && !pending.isEmpty(); n++) {
                var next = pending.removeFirst();
                loading++;
                var _ =
                        world.getChunkAtAsync(next.x(), next.z(), true)
                                .whenCompleteAsync(
                                        (chunk, error) -> ready(next, chunk, error),
                                        kit.tasks().main());
            }
            if (loading == 0 && active.isEmpty() && pending.isEmpty()) {
                task.cancel();
                if (conflicts > 0)
                    done.completeExceptionally(
                            new IllegalStateException("Preserved map conflicts: " + conflicts));
                else done.complete(null);
            }
        } catch (RuntimeException error) {
            stop(error);
        }
    }

    private boolean safe(Work work) {
        int x = work.chunk.getX() * 16 + 8, z = work.chunk.getZ() * 16 + 8;
        if (world.getPlayers().stream()
                .anyMatch(
                        player ->
                                Math.abs(player.getX() - x) < 32
                                        && Math.abs(player.getZ() - z) < 32)) return false;
        if (work.chunk.getPersistentDataContainer().has(kit.key("islet_v1"))) return false;
        for (Edit edit : work.section.edits()) {
            var block = work.chunk.getBlock(edit.x(), edit.y(), edit.z());
            if (block.getType() == edit.to()) continue;
            if (block.getType() != edit.from()) return false;
            if (edit.from() == Material.WATER
                    && block.getBlockData() instanceof Levelled water
                    && water.getLevel() != 0) return false;
        }
        return true;
    }

    private void ready(Section part, @Nullable Chunk chunk, @Nullable Throwable error) {
        loading--;
        if (done.isDone()) return;
        if (error != null || chunk == null || !chunk.isLoaded()) {
            stop(
                    new IllegalStateException(
                            "Missing navigation chunk " + part.x() + "," + part.z(), error));
            return;
        }
        try {
            active.add(new Work(part, chunk, chunk.addPluginChunkTicket(kit.plugin())));
        } catch (RuntimeException failure) {
            stop(failure);
        }
    }

    private void release(Work work) {
        if (work.held) work.chunk.removePluginChunkTicket(kit.plugin());
    }

    private void stop(Throwable error) {
        task.cancel();
        while (!active.isEmpty()) release(active.removeFirst());
        done.completeExceptionally(error);
    }
}
