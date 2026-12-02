package wiki.creeper.harbor.world.chart;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Samples the real world under a chart (proposed): one block column per map pixel, chunk by chunk,
 * a few chunk loads at a time so the server keeps its tick. Chunks that were never generated stay
 * unknown (nothing is generated). Main thread only; the result completes on the main thread.
 */
final class ChartSurvey {

    /** Chunk loads in flight at once. */
    private static final int IN_FLIGHT = 8;

    private final World world;
    private final ChartTerrain.Builder out;
    private final Deque<Long> queue = new ArrayDeque<>();
    private final Map<Long, List<int[]>> pixels = new HashMap<>();
    private final CompletableFuture<ChartTerrain> done = new CompletableFuture<>();
    private final Executor main;
    private int inFlight;
    private BukkitTask task;

    private ChartSurvey(Plugin plugin, World world, ChartMask mask) {
        this.world = world;
        this.out = new ChartTerrain.Builder(mask);
        this.main = Bukkit.getScheduler().getMainThreadExecutor(plugin);
        for (int py = 0; py < ChartTerrain.SIZE; py++) {
            for (int px = 0; px < ChartTerrain.SIZE; px++) {
                int bx = ChartTerrain.blockX(mask, px);
                int bz = ChartTerrain.blockZ(mask, py);
                long key = key(bx >> 4, bz >> 4);
                pixels.computeIfAbsent(key, k -> new ArrayList<>()).add(new int[] {px, py, bx, bz});
            }
        }
        queue.addAll(pixels.keySet());
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    static CompletableFuture<ChartTerrain> run(Plugin plugin, World world, ChartMask mask) {
        return new ChartSurvey(plugin, world, mask).done;
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private void tick() {
        while (inFlight < IN_FLIGHT && !queue.isEmpty()) {
            long key = queue.poll();
            int cx = (int) (key >> 32);
            int cz = (int) key;
            if (!world.isChunkGenerated(cx, cz)) {
                continue;
            }
            inFlight++;
            var _ =
                    world.getChunkAtAsync(cx, cz, false)
                            .thenAcceptAsync(
                                    chunk -> {
                                        inFlight--;
                                        if (chunk != null) {
                                            sample(chunk, pixels.getOrDefault(key, List.of()));
                                        }
                                    },
                                    main)
                            .exceptionally(
                                    e -> {
                                        main.execute(() -> inFlight--);
                                        return null;
                                    });
        }
        if (queue.isEmpty() && inFlight == 0) {
            task.cancel();
            done.complete(out.build());
        }
    }

    private void sample(Chunk chunk, List<int[]> list) {
        int sea = world.getSeaLevel();
        int min = world.getMinHeight();
        for (int[] p : list) {
            int lx = p[2] & 15;
            int lz = p[3] & 15;
            int top = world.getHighestBlockYAt(p[2], p[3], HeightMap.WORLD_SURFACE);
            if (!water(chunk.getBlock(lx, top, lz))) {
                out.land(p[0], p[1], top - sea);
                continue;
            }
            int y = top;
            while (y > min && water(chunk.getBlock(lx, y, lz))) {
                y--;
            }
            out.water(p[0], p[1], top - y);
        }
    }

    private static boolean water(Block block) {
        Material type = block.getType();
        if (type == Material.WATER
                || type == Material.BUBBLE_COLUMN
                || type == Material.KELP
                || type == Material.KELP_PLANT
                || type == Material.SEAGRASS
                || type == Material.TALL_SEAGRASS) {
            return true;
        }
        BlockData data = block.getBlockData();
        return data instanceof Waterlogged w && w.isWaterlogged();
    }
}
