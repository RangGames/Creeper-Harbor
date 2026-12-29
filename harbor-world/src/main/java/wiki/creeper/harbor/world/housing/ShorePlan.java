package wiki.creeper.harbor.world.housing;

import java.util.*;
import java.util.function.Predicate;

/** Coordinates relative to one plot centre. */
record ShorePlan(int x, int z) {
    static int limit(int size) {
        if (size >= 128) return 768;
        if (size >= 100) return 512;
        if (size >= 80) return 384;
        if (size >= 64) return 256;
        return size >= 48 ? 128 : 0;
    }

    int key() {
        return (x << 16) | (z & 65535);
    }

    boolean lane() {
        return Math.abs(x) <= 4 && z >= 9 && !IslandLayout.pier(x, z);
    }

    boolean blocked(int height, int y, boolean placing) {
        if (placing && lane()) return true;
        return height < 0 && y <= Math.max(-2, height);
    }

    int height(int cx, int cz) {
        return IslandLayout.height(x, z, cx + x, cz + z);
    }

    List<ShorePlan> adjacent() {
        return List.of(
                new ShorePlan(x - 1, z),
                new ShorePlan(x + 1, z),
                new ShorePlan(x, z - 1),
                new ShorePlan(x, z + 1));
    }

    private int distance(ShorePlan p) {
        int dx = x - p.x, dz = z - p.z;
        return dx * dx + dz * dz;
    }

    List<ShorePlan> select(
            int cx, int cz, int size, Set<Integer> used, int count, Predicate<ShorePlan> clear) {
        int max = Math.min(count, limit(size) - used.size());
        if (count < 1
                || count > 64
                || max < 1
                || adjacent().stream()
                        .noneMatch(p -> used.contains(p.key()) || p.height(cx, cz) >= -2))
            return List.of();
        var queue =
                new PriorityQueue<>(
                        Comparator.comparingInt(this::distance)
                                .thenComparingInt(ShorePlan::x)
                                .thenComparingInt(ShorePlan::z));
        var seen = new HashSet<ShorePlan>();
        var result = new ArrayList<ShorePlan>();
        queue.add(this);
        while (!queue.isEmpty() && result.size() < max) {
            var p = queue.remove();
            if (!seen.add(p)
                    || p.x < -size / 2
                    || p.z < -size / 2
                    || p.x >= size / 2
                    || p.z >= size / 2
                    || p.lane()
                    || IslandLayout.pier(p.x, p.z)
                    || used.contains(p.key())
                    || p.height(cx, cz) >= -2
                    || !clear.test(p)) continue;
            result.add(p);
            queue.addAll(p.adjacent());
        }
        return List.copyOf(result);
    }
}
