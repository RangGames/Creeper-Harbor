package wiki.creeper.harbor.world.ship;

/** Block columns crossed by the 1.375-wide vanilla boat before the next ice check. */
final class IceChannel {
    private IceChannel() {}

    private static final double HALF_BEAM = 11.0 / 16;
    private static final double REACH = 1.75;
    private static final double EPSILON = 1e-8;

    interface Column {
        void open(int x, int z);
    }

    /** The direction is a horizontal unit vector. Never cut a block twice in the same pass. */
    static void ahead(double x, double z, double dx, double dz, Column column) {
        // Sweep the axis-aligned hull, not just the bow. On diagonal courses, point samples
        // leave isolated corners which stop the boat even when both center blocks are water.
        double endX = x + REACH * dx;
        double endZ = z + REACH * dz;
        int minX = (int) Math.floor(Math.min(x, endX) - HALF_BEAM);
        int maxX = (int) Math.floor(Math.max(x, endX) + HALF_BEAM);
        int minZ = (int) Math.floor(Math.min(z, endZ) - HALF_BEAM);
        int maxZ = (int) Math.floor(Math.max(z, endZ) + HALF_BEAM);
        // Minecraft resolves X and Z separately, so both corners of the swept
        // box must stay clear even if a straight ray misses them.
        double radius = HALF_BEAM + 0.5;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                double rx = bx + 0.5 - x;
                double rz = bz + 0.5 - z;
                if (Math.abs(rx) < radius - EPSILON
                        && Math.abs(rz) < radius - EPSILON
                        && rx * dx + rz * dz <= EPSILON) continue;
                column.open(bx, bz);
            }
        }
    }
}
