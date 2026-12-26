package wiki.creeper.harbor.boss.dungeon;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedMarker;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * One fair main-thread budget across parties. File reads and NBT expansion run on workers. Bukkit
 * palette creation, chunk holds, block writes, and completion callbacks stay on the server thread.
 */
final class RoomAssembler {
    private static final long BUDGET_NANOS = 4_000_000L;
    private static final int QUANTUM = 128;

    private record Hold(UUID world, int x, int z) {}

    private final Map<Hold, Integer> holds = new HashMap<>();
    private final Map<String, CompletableFuture<RoomTemplate>> cache = new HashMap<>();
    private final Queue<Runnable> work = new ArrayDeque<>();
    private boolean scheduled;
    private final Plugin plugin;
    private final Tasks tasks;
    private final Path structures;
    private final Logger log;

    RoomAssembler(Plugin plugin, Tasks tasks, Logger log, Path structures) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.log = log;
        this.structures = structures.normalize();
    }

    private void enqueue(Runnable action) {
        work.add(action);
        if (!scheduled) {
            scheduled = true;
            var _ = tasks.later(1, this::pump);
        }
    }

    private void pump() {
        long start = System.nanoTime();
        int steps = 0;
        try {
            do {
                work.remove().run();
            } while (!work.isEmpty() && ++steps < 40 && System.nanoTime() - start < BUDGET_NANOS);
        } finally {
            scheduled = !work.isEmpty();
            if (scheduled) {
                var _ = tasks.later(1, this::pump);
            }
        }
    }

    void reload() {
        cache.clear();
    }

    private CompletableFuture<RoomTemplate> template(String name) {
        return cache.computeIfAbsent(
                name,
                key -> {
                    CompletableFuture<RoomTemplate> f = new CompletableFuture<>();
                    var _ =
                            tasks.supplyAsync(
                                            () -> {
                                                Path file =
                                                        structures
                                                                .resolve(key + ".nbt")
                                                                .normalize();
                                                if (!file.startsWith(structures))
                                                    throw new IllegalArgumentException(key);
                                                try {
                                                    if (Files.size(file) > 8 * 1024 * 1024)
                                                        throw new IOException(
                                                                "Compressed structure too large");
                                                    return RoomTemplate.read(
                                                            Files.readAllBytes(file));
                                                } catch (IOException ex) {
                                                    throw new UncheckedIOException(ex);
                                                }
                                            })
                                    .whenCompleteAsync(
                                            (prepared, err) -> {
                                                if (err != null) {
                                                    f.completeExceptionally(err);
                                                    return;
                                                }
                                                enqueue(
                                                        () -> {
                                                            try {
                                                                f.complete(prepared.materialize());
                                                            } catch (IOException
                                                                    | RuntimeException ex) {
                                                                f.completeExceptionally(ex);
                                                            }
                                                        });
                                            },
                                            tasks.main());
                    return f;
                });
    }

    /** Decode each distinct structure once, and check the entire pool before charging entry. */
    CompletableFuture<Void> prepare(DungeonDef dungeon) {
        var jobs =
                dungeon.rooms().stream()
                        .map(r -> template(r.structure()).thenAccept(t -> t.validate(r)))
                        .toList();
        return CompletableFuture.allOf(jobs.toArray(CompletableFuture<?>[]::new));
    }

    private static List<Hold> chunks(PlacedRoom room) {
        World w = room.origin().getWorld();
        int x = room.origin().getBlockX(), z = room.origin().getBlockZ();
        List<Hold> out = new ArrayList<>();
        for (int cx = x >> 4; cx <= (x + room.size().getBlockX() - 1) >> 4; cx++)
            for (int cz = z >> 4; cz <= (z + room.size().getBlockZ() - 1) >> 4; cz++)
                out.add(new Hold(w.getUID(), cx, cz));
        return out;
    }

    private void hold(World w, Hold key) {
        if (!holds.containsKey(key)) w.addPluginChunkTicket(key.x, key.z, plugin);
        holds.merge(key, 1, Integer::sum);
    }

    private void release(World w, Hold key) {
        Integer n = holds.get(key);
        if (n == null) return;
        if (n > 1) holds.put(key, n - 1);
        else {
            holds.remove(key);
            w.removePluginChunkTicket(key.x, key.z, plugin);
        }
    }

    void release(List<PlacedRoom> rooms) {
        for (PlacedRoom room : rooms)
            for (Hold key : chunks(room)) release(room.origin().getWorld(), key);
    }

    /** The caller owns the tickets on success. Partial work always releases its own holds. */
    CompletableFuture<List<PlacedRoom>> place(
            List<DungeonDef.Room> defs,
            World w,
            DungeonBalance balance,
            int cell,
            int startX,
            BooleanSupplier valid) {
        if (!DungeonWorld.dedicated(w.getName())
                || cell < 0
                || cell > balance.cells()
                || startX < 0)
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Invalid dungeon cell"));
        List<CompletableFuture<RoomTemplate>> jobs =
                defs.stream().map(d -> template(d.structure())).toList();
        return CompletableFuture.allOf(jobs.toArray(CompletableFuture<?>[]::new))
                .thenComposeAsync(
                        _ -> {
                            List<RoomTemplate> templates =
                                    jobs.stream().map(CompletableFuture::join).toList();
                            List<PlacedRoom> rooms = new ArrayList<>();
                            int x = startX;
                            for (int i = 0; i < defs.size(); i++) {
                                RoomTemplate t = templates.get(i);
                                DungeonDef.Room def = defs.get(i);
                                t.validate(def);
                                Location origin =
                                        DungeonWorld.cellOrigin(w, balance, cell)
                                                .add(x, 0, -Math.floorDiv(t.size().getBlockZ(), 2));
                                if (origin.getBlockY() < w.getMinHeight()
                                        || origin.getBlockY() + t.size().getBlockY()
                                                > w.getMaxHeight())
                                    throw new IllegalArgumentException(
                                            "Dungeon outside world height");
                                List<PlacedMarker> markers = new ArrayList<>();
                                t.markers()
                                        .forEach(
                                                (n, marker) ->
                                                        markers.add(
                                                                new PlacedMarker(
                                                                        marker,
                                                                        origin.clone()
                                                                                .add(
                                                                                        t.x(n),
                                                                                        t.y(n),
                                                                                        t.z(n)))));
                                rooms.add(
                                        new PlacedRoom(
                                                def, origin, t.size(), List.copyOf(markers)));
                                x += t.size().getBlockX();
                            }
                            var footprint =
                                    new RoomFootprint(
                                            plugin,
                                            w,
                                            balance.baseY(),
                                            Math.multiplyExact(cell, balance.cellSpacing()),
                                            startX,
                                            rooms);
                            Job job = new Job(w, balance, templates, rooms, valid, footprint);
                            job.start();
                            return job.result;
                        },
                        tasks.main());
    }

    private final class Job {
        final World w;
        final DungeonBalance balance;
        final List<RoomTemplate> templates;
        final List<PlacedRoom> rooms;
        final BooleanSupplier valid;
        final RoomFootprint footprint;
        final CompletableFuture<List<PlacedRoom>> result = new CompletableFuture<>();
        final List<Hold> acquired = new ArrayList<>();
        int room;
        int index;

        Job(
                World w,
                DungeonBalance balance,
                List<RoomTemplate> templates,
                List<PlacedRoom> rooms,
                BooleanSupplier valid,
                RoomFootprint footprint) {
            this.w = w;
            this.balance = balance;
            this.templates = templates;
            this.rooms = rooms;
            this.valid = valid;
            this.footprint = footprint;
        }

        void start() {
            List<CompletableFuture<Void>> requests = new ArrayList<>();
            try {
                List<Hold> tickets = new ArrayList<>();
                for (PlacedRoom r : rooms) tickets.addAll(chunks(r));
                for (var chunk : footprint.chunks())
                    tickets.add(new Hold(w.getUID(), chunk.x(), chunk.z()));
                for (Hold key : tickets) {
                    requests.add(
                            w.getChunkAtAsync(key.x, key.z, true)
                                    .thenAcceptAsync(
                                            chunk -> {
                                                if (result.isDone()) return;
                                                if (chunk == null)
                                                    throw new IllegalStateException(
                                                            "Chunk unavailable");
                                                hold(w, key);
                                                acquired.add(key);
                                            },
                                            tasks.main()));
                }
                var _ =
                        CompletableFuture.allOf(requests.toArray(CompletableFuture<?>[]::new))
                                .orTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                                .whenCompleteAsync(
                                        (_, err) -> {
                                            if (err != null) fail(err);
                                            else enqueue(this::step);
                                        },
                                        tasks.main());
            } catch (RuntimeException ex) {
                fail(ex);
            }
        }

        void fail(Throwable err) {
            if (result.isDone()) return;
            acquired.forEach(k -> release(w, k));
            result.completeExceptionally(err);
        }

        void step() {
            try {
                if (!valid.getAsBoolean())
                    throw new IllegalStateException("Room assignment expired");
                if (!footprint.ready(QUANTUM)) {
                    enqueue(this::step);
                    return;
                }
                if (room == rooms.size()) {
                    for (var chunk : footprint.chunks())
                        release(w, new Hold(w.getUID(), chunk.x(), chunk.z()));
                    result.complete(rooms);
                    return;
                }
                PlacedRoom p = rooms.get(room);
                RoomTemplate t = templates.get(room);
                var origin = p.origin();
                int end = Math.min(t.volume(), index + QUANTUM);
                for (; index < end; index++) {
                    var block =
                            w.getBlockAt(
                                    origin.getBlockX() + t.x(index),
                                    origin.getBlockY() + t.y(index),
                                    origin.getBlockZ() + t.z(index));
                    t.write(block, index, balance);
                }
                if (index == t.volume()) {
                    log.debug(
                            "던전 방 {} 배치 · 블록 {}개 · 표식 {}개",
                            p.def().id(),
                            index,
                            p.markers().size());
                    room++;
                    index = 0;
                }
                enqueue(this::step);
            } catch (RuntimeException ex) {
                fail(ex);
            }
        }
    }
}
