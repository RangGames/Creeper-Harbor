package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import wiki.creeper.harbor.boss.instance.InstanceWorld;
import wiki.creeper.harbor.boss.logic.RaftCells;

/** Never hide terrain with the temporary raft. Old worlds can still generate normal hills. */
final class RaftWaters {
    private static final int RADIUS = 20;
    private static final int SURFACE = InstanceWorld.SURFACE;
    private final EncounterManager mgr;
    private final Set<Integer> ready = new HashSet<>();
    private final Map<Integer, Long> retryAfter = new HashMap<>();

    RaftWaters(EncounterManager mgr) {
        this.mgr = mgr;
    }

    /** Read one chunk at a time. No permanent chunk tickets and no writes. */
    void prepare(World sea, int count) {
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (int index = 0; index < count; index++) {
            int slot = index;
            chain = chain.thenComposeAsync(_ -> inspect(sea, slot), mgr.tasks().main());
        }
        var _ =
                chain.thenRunAsync(
                        () ->
                                mgr.log()
                                        .info(
                                                "그놈 전용 해역 {} 준비 완료 · {}/{}곳",
                                                sea.getName(),
                                                ready.size(),
                                                count),
                        mgr.tasks().main());
    }

    private CompletableFuture<Void> inspect(World sea, int slot) {
        retryAfter.remove(slot);
        CompletableFuture<Boolean> chain = CompletableFuture.completedFuture(true);
        int cx = RaftCells.x(slot) >> 4;
        int cz = RaftCells.z() >> 4;
        // Each center is at offset 8 in its chunk. The 41x41 footprint covers nine chunks.
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                int chunkX = x, chunkZ = z;
                chain =
                        chain.thenComposeAsync(
                                ok -> {
                                    if (!ok) return CompletableFuture.completedFuture(false);
                                    return sea.getChunkAtAsync(chunkX, chunkZ, true)
                                            .orTimeout(30, TimeUnit.SECONDS)
                                            .thenApplyAsync(
                                                    chunk -> chunk != null && clear(slot, chunk),
                                                    mgr.tasks().main());
                                },
                                mgr.tasks().main());
            }
        }
        return chain.handleAsync(
                (ok, err) -> {
                    if (err != null) mgr.log().warn("그놈 전장 {}번 청크 준비 실패", slot, err);
                    if (Boolean.TRUE.equals(ok)) ready.add(slot);
                    else retryAfter.put(slot, mgr.now() + 60 * 20);
                    return null;
                },
                mgr.tasks().main());
    }

    /** Recheck loaded chunks in case a block was added between expeditions. */
    boolean available(World sea, int slot) {
        if (!ready.contains(slot)) {
            // A cleared obstruction or a transient load failure should not require a restart.
            if (mgr.now() >= retryAfter.getOrDefault(slot, Long.MAX_VALUE)) {
                var _ = inspect(sea, slot);
            }
            return false;
        }
        int cx = RaftCells.x(slot) >> 4;
        int cz = RaftCells.z() >> 4;
        for (int x = cx - 1; x <= cx + 1; x++) {
            for (int z = cz - 1; z <= cz + 1; z++) {
                if (sea.isChunkLoaded(x, z) && !clear(slot, sea.getChunkAt(x, z))) {
                    ready.remove(slot);
                    retryAfter.put(slot, mgr.now() + 60 * 20);
                    return false;
                }
            }
        }
        return true;
    }

    private boolean clear(int slot, Chunk chunk) {
        int x0 = chunk.getX() << 4, z0 = chunk.getZ() << 4;
        int cx = RaftCells.x(slot), cz = RaftCells.z();
        for (int x = Math.max(x0, cx - RADIUS); x <= Math.min(x0 + 15, cx + RADIUS); x++) {
            for (int z = Math.max(z0, cz - RADIUS); z <= Math.min(z0 + 15, cz + RADIUS); z++) {
                for (int y = SURFACE - 3; y <= SURFACE + 12; y++) {
                    Material type = chunk.getBlock(x - x0, y, z - z0).getType();
                    if (clearAt(y, type)) continue;
                    mgr.log().warn("그놈 전장 {}번 장애물 · X {} Y {} Z {} · {}", slot, x, y, z, type);
                    return false;
                }
            }
        }
        return true;
    }

    static boolean clearAt(int y, Material type) {
        return y <= SURFACE
                ? type == Material.WATER
                : type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR;
    }
}
