package wiki.creeper.harbor.world.ship;

import org.jspecify.annotations.Nullable;

/** Nearest launch point. All Y values are the first air block above the water. */
final class LaunchSearch {
    private LaunchSearch() {}

    record Cell(int x, int y, int z) {}

    @FunctionalInterface
    interface Clear {
        boolean at(int x, int y, int z);
    }

    static @Nullable Cell nearest(
            double x, double y, double z, double radius, @Nullable Integer sea, Clear clear) {
        int r = (int) Math.ceil(Math.clamp(radius, 0, 16));
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        // Pier decks can be two blocks above the open sea. Never launch from a distant roof.
        if (sea != null && Math.abs((long) sea - by) > 2) return null;
        int low = sea == null ? by - 1 : sea;
        int high = sea == null ? by + 2 : sea;
        double best = radius * radius;
        Cell result = null;
        for (int i = bx - r; i <= bx + r; i++) {
            for (int j = bz - r; j <= bz + r; j++) {
                double dx = i + .5 - x, dz = j + .5 - z;
                double horizontal = dx * dx + dz * dz;
                if (horizontal > best) continue;
                for (int h = low; h <= high; h++) {
                    double distance = horizontal + (h - y) * (h - y);
                    if (distance > best || (result != null && distance == best)) continue;
                    if (clear.at(i, h, j)) {
                        result = new Cell(i, h, j);
                        best = distance;
                    }
                }
            }
        }
        return result;
    }
}
