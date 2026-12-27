package wiki.creeper.harbor.npc.cutscene;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.content.CutsceneDef;
import wiki.creeper.harbor.npc.content.Spot;
import wiki.creeper.harbor.npc.logic.CameraPlan;

/** Keeps remote cameras valid across cold starts and long cuts. All ticket changes run on main. */
final class SceneChunks {
    // Bound a failed world load without allowing a late callback to start a cancelled scene
    // (proposed).
    private static final int LOAD_SECONDS = 15;

    private final Plugin plugin;
    private final Tasks tasks;
    private final Worlds worlds;
    private final Logger log;
    private final Map<Cell, Integer> owners = new HashMap<>();

    SceneChunks(Plugin plugin, Tasks tasks, Worlds worlds, Logger log) {
        this.plugin = plugin;
        this.tasks = tasks;
        this.worlds = worlds;
        this.log = log;
    }

    record Cell(UUID world, int x, int z) {
        Cell(UUID world, Spot spot) {
            this(world, ((int) Math.floor(spot.x())) >> 4, ((int) Math.floor(spot.z())) >> 4);
        }

        static Set<Cell> destinations(
                UUID world, List<CameraPlan.Move> moves, List<CutsceneDef.Actor> actors) {
            Set<Cell> cells = new LinkedHashSet<>();
            // A hard cut must not load the sea between the shots.
            for (var move : moves) cells.add(new Cell(world, move.target()));
            for (var actor : actors) {
                for (var key : actor.path()) cells.add(new Cell(world, key.pos()));
            }
            return cells;
        }
    }

    /** One set per group. Independent groups can watch the same scene at different times. */
    CompletableFuture<Void> prepare(List<Playback> viewers, int step) {
        if (viewers.stream().allMatch(pb -> pb.finished))
            return CompletableFuture.completedFuture(null);
        var def = viewers.getFirst().def;
        var world = worlds.world(def.world()).orElseThrow();
        var moves = CameraPlan.plan(def.camera(), step);
        viewers.forEach(pb -> pb.moves = moves);
        var cells = Cell.destinations(world.getUID(), moves, def.actors());
        var lease = new Lease(world);
        var _ =
                CompletableFuture.allOf(
                                viewers.stream()
                                        .map(pb -> pb.future)
                                        .toArray(CompletableFuture[]::new))
                        .whenCompleteAsync((v, ex) -> lease.close(), tasks.main());
        List<CompletableFuture<Void>> loads = new ArrayList<>();
        for (Cell cell : cells) {
            loads.add(
                    world.getChunkAtAsync(cell.x(), cell.z(), true)
                            .thenAcceptAsync(chunk -> lease.retain(cell), tasks.main()));
        }
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .orTimeout(LOAD_SECONDS, TimeUnit.SECONDS);
    }

    private final class Lease {
        private final List<Cell> held = new ArrayList<>();
        private final World world;
        private boolean closed;

        Lease(World world) {
            this.world = world;
        }

        void retain(Cell cell) {
            if (closed) return;
            // A ticket already held by another part of the same plugin is not ours to remove.
            if (!owners.containsKey(cell)
                    && !world.addPluginChunkTicket(cell.x(), cell.z(), plugin)) return;
            owners.merge(cell, 1, Integer::sum);
            held.add(cell);
        }

        void close() {
            closed = true;
            for (Cell cell : held) {
                if (owners.computeIfPresent(cell, (k, n) -> n == 1 ? null : n - 1) != null)
                    continue;
                try {
                    world.removePluginChunkTicket(cell.x(), cell.z(), plugin);
                } catch (RuntimeException e) {
                    log.warn("컷씬 청크 해제 실패: {}", cell, e);
                }
            }
            held.clear();
        }
    }
}
