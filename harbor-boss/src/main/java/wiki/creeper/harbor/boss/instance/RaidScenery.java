package wiki.creeper.harbor.boss.instance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.core.task.Tasks;

/** Persistent scenery only in the dedicated galleon world. No writes to the ship or combat zone. */
final class RaidScenery {
    static final String WORLD = "harbor_instance";
    private static final String RAID = "boss/trench_lord_raid";

    private record Region(int x, int z) {}

    private record Voxel(int x, int y, int z, Material type) {
        void addTo(Map<Region, List<Voxel>> groups) {
            groups.computeIfAbsent(new Region(x >> 4, z >> 4), _ -> new ArrayList<>()).add(this);
        }

        void check(Material old) {
            if (old == type) return;
            // Air and water here are read-only clearance requirements, never replacement blocks.
            boolean ok =
                    type == Material.AIR
                            ? old.isAir()
                            : type != Material.WATER && (old.isAir() || old == Material.WATER);
            if (!ok)
                throw new IllegalStateException(
                        "Raid terrain conflict at "
                                + x
                                + ", "
                                + y
                                + ", "
                                + z
                                + ": expected "
                                + type
                                + ", found "
                                + old);
        }
    }

    private final Tasks tasks;
    private final Logger log;
    private final Map<Integer, Location> ready = new HashMap<>();

    RaidScenery(Tasks tasks, Logger log) {
        this.tasks = tasks;
        this.log = log;
    }

    static boolean dedicated(BossDef def) {
        return def.arena().mode() == BossDef.ArenaMode.INSTANCE
                && def.id().id().path().equals(RAID)
                && WORLD.equals(def.arena().world());
    }

    boolean ready(BossDef def, int slot, Location at) {
        return !dedicated(def) || at.equals(ready.get(slot));
    }

    /** Build one cell at a time and publish each one as soon as its entire structure is safe. */
    void prepare(List<Location> centers) {
        var blocks = RaidLayout.blocks();
        CompletableFuture<Void> series = CompletableFuture.completedFuture(null);
        for (int index = 0; index < centers.size(); index++) {
            int slot = index;
            Location center = centers.get(index);
            series =
                    series.thenComposeAsync(
                            _ ->
                                    build(slot, center, blocks)
                                            .exceptionally(
                                                    err -> {
                                                        log.error(
                                                                "레이드 {}번 공간을 준비하지 못해 배정을 중단했습니다",
                                                                slot,
                                                                err);
                                                        return null;
                                                    }),
                            tasks.main());
        }
    }

    CompletableFuture<Void> build(int slot, Location at, Map<RaidLayout.Cell, String> blocks) {
        World world = at.getWorld();
        ready.remove(slot);
        if (!WORLD.equals(world.getName()) || at.getBlockY() != InstanceWorld.SURFACE + 3) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Unexpected raid world or deck height"));
        }
        Map<Region, List<Voxel>> pieces = new LinkedHashMap<>();
        for (var e : blocks.entrySet()) {
            RaidLayout.Cell c = e.getKey();
            int x = at.getBlockX() + c.x(), z = at.getBlockZ() + c.z();
            new Voxel(x, at.getBlockY() + c.y(), z, Material.valueOf(e.getValue())).addTo(pieces);
        }
        Builder b = new Builder(world);
        // A legacy dimension may still generate hills. Check all chunks before the first write.
        return b.visit(clearance(at), false)
                .thenComposeAsync(_ -> b.visit(pieces, false), tasks.main())
                .thenComposeAsync(_ -> b.visit(pieces, true), tasks.main())
                .thenRunAsync(
                        () -> {
                            ready.put(slot, at.clone());
                            log.info(
                                    "레이드 {}번 공간 준비 완료 · 구조물 {}칸 · 설치 {}칸 · 승선 위치 10곳",
                                    slot,
                                    blocks.size(),
                                    b.changed);
                        },
                        tasks.main());
    }

    /** Check the sea, the moving deck envelope and headroom at all ten berths. */
    private static Map<Region, List<Voxel>> clearance(Location center) {
        Map<Region, List<Voxel>> checks = new LinkedHashMap<>();
        int x0 = center.getBlockX(), z0 = center.getBlockZ();
        for (int x = -34; x <= 34; x++) {
            for (int z = -34; z <= 34; z++) {
                if (x * x + z * z > 34 * 34) continue;
                for (int y = InstanceWorld.SURFACE - 1; y <= InstanceWorld.SURFACE + 6; y++) {
                    new Voxel(
                                    x0 + x,
                                    y,
                                    z0 + z,
                                    y <= InstanceWorld.SURFACE ? Material.WATER : Material.AIR)
                            .addTo(checks);
                }
            }
        }
        for (int i = 0; i < 10; i++) {
            var c = RaidLayout.berth(i);
            for (int dy = 0; dy < 3; dy++)
                new Voxel(x0 + c.x(), center.getBlockY() + c.y() + dy, z0 + c.z(), Material.AIR)
                        .addTo(checks);
        }
        return checks;
    }

    private final class Builder {
        final World world;
        int changed;

        Builder(World world) {
            this.world = world;
        }

        CompletableFuture<Void> visit(Map<Region, List<Voxel>> groups, boolean install) {
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (var p : groups.entrySet()) {
                chain =
                        chain.thenComposeAsync(
                                _ -> load(p.getKey(), p.getValue(), install), tasks.main());
            }
            return chain;
        }

        CompletableFuture<Void> load(Region key, List<Voxel> blocks, boolean install) {
            return world.getChunkAtAsync(key.x, key.z, true)
                    .orTimeout(30, TimeUnit.SECONDS)
                    .thenComposeAsync(
                            chunk -> {
                                if (chunk == null)
                                    throw new IllegalStateException("Missing scenery chunk");
                                CompletableFuture<Void> result = new CompletableFuture<>();
                                batch(blocks, 0, result, install);
                                return result;
                            },
                            tasks.main());
        }

        void batch(List<Voxel> blocks, int start, CompletableFuture<Void> result, boolean install) {
            try {
                int next = start;
                long now = System.nanoTime();
                do {
                    Voxel v = blocks.get(next++);
                    var block = world.getBlockAt(v.x, v.y, v.z);
                    Material old = block.getType();
                    if (old == v.type) continue;
                    v.check(old);
                    if (!install) continue;
                    block.setType(v.type, false);
                    changed++;
                } while (next < blocks.size()
                        && next - start < 512
                        && System.nanoTime() - now < 3_000_000L);
                int resume = next;
                // A future for an already-loaded chunk may complete inline. Yield even at its end.
                var _ =
                        tasks.later(
                                1,
                                () -> {
                                    if (resume == blocks.size()) result.complete(null);
                                    else batch(blocks, resume, result, install);
                                });
            } catch (RuntimeException ex) {
                result.completeExceptionally(ex);
            }
        }
    }
}
