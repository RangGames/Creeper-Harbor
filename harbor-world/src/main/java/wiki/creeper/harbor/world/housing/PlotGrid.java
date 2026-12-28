package wiki.creeper.harbor.world.housing;

/**
 * Assigns one persistent ocean cell per island in spiral order from the origin. Plot index n and
 * cell (gx, gz) convert both ways. A plot sits size×size at the center of its cell and grows around
 * the center. No server API (unit tests).
 */
public final class PlotGrid {

    private PlotGrid() {}

    /** Cell coordinates. */
    public record Cell(int x, int z) {}

    /** Plot bounds (blocks, both ends inclusive). */
    public record Bounds(int minX, int minZ, int maxX, int maxZ) {

        public boolean contains(double x, double z) {
            return x >= minX && x < maxX + 1 && z >= minZ && z < maxZ + 1;
        }

        public int sideLength() {
            return maxX - minX + 1;
        }

        public double centerX() {
            return (minX + maxX + 1) / 2.0;
        }

        public double centerZ() {
            return (minZ + maxZ + 1) / 2.0;
        }
    }

    public static Cell cell(long n) {
        var cell = wiki.creeper.harbor.core.api.PlotAllocation.cell(n);
        return new Cell(cell.x(), cell.z());
    }

    /** Cell → plot index (inverse of {@link #cell}). */
    public static long index(int x, int z) {
        if (x == 0 && z == 0) {
            return 0;
        }
        long k = Math.max(Math.abs(x), Math.abs(z));
        long side = 2 * k;
        long start = (2 * k - 1) * (2 * k - 1);
        if (x == k && z > -k) {
            return start + (z + k - 1);
        }
        if (z == k) {
            return start + side + (k - 1 - x);
        }
        if (x == -k) {
            return start + 2 * side + (k - 1 - z);
        }
        return start + 3 * side + (x + k - 1);
    }

    /** Cell containing the block coordinates. */
    public static Cell cellAt(double x, double z, int cellSize) {
        return new Cell(
                Math.floorDiv((int) Math.floor(x), cellSize),
                Math.floorDiv((int) Math.floor(z), cellSize));
    }

    /** size×size plot bounds at the center of the cell. */
    public static Bounds bounds(Cell cell, int cellSize, int size) {
        int offset = (cellSize - size) / 2;
        int minX = cell.x() * cellSize + offset;
        int minZ = cell.z() * cellSize + offset;
        return new Bounds(minX, minZ, minX + size - 1, minZ + size - 1);
    }

    /**
     * n items spread evenly through the list (the middle of each equal share), e.g. which blocks of
     * a larger tank get the fish anchors.
     */
    public static <T> java.util.List<T> spread(java.util.List<T> items, int n) {
        java.util.List<T> out = new java.util.ArrayList<>(n);
        for (int k = 0; k < n; k++) {
            out.add(items.get((int) ((k + 0.5) * items.size() / n)));
        }
        return out;
    }

    /** Size determined by the best cross-season reputation tier (never shrinks once grown, D11). */
    public static int size(int current, int bestTier, int largeTier, int baseSize, int largeSize) {
        int wanted = bestTier >= largeTier ? largeSize : baseSize;
        return Math.max(current, wanted);
    }
}
