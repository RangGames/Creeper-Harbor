package wiki.creeper.harbor.world.housing;

/** Integer coordinates are relative to the block at the cell centre. */
record IslandLayout(int cell, int floorY) {
    int local(int coordinate) {
        return local(coordinate, cell);
    }

    static int next(int size, int limit) {
        for (int edge : new int[] {32, 48, 64, 80, 100, 128}) {
            if (edge > size && edge <= limit) return edge;
        }
        return -1;
    }

    static int local(int coordinate, int cell) {
        return Math.floorMod(coordinate, cell) - cell / 2;
    }

    static boolean pier(int x, int z) {
        return z >= 4 && z <= 14 && Math.abs(x) <= (z >= 11 ? 3 : 2);
    }

    static int height(int x, int z, int worldX, int worldZ) {
        if (Math.abs(x) > 24 || Math.abs(z) > 24) return -15;
        double radius = Math.hypot(x, (z + 2) * 1.16);
        double shape =
                radius
                        + 0.95 * Math.sin(x * 0.6 + z * 0.31)
                        + 0.7 * Math.cos(z * 0.73 - x * 0.17)
                        + 0.4 * Math.sin((worldX - x) * 0.17 + (worldZ - z) * 0.31);
        if (shape < 7.6 || radius < 6) return 0;
        if (shape < 10.3) return -1;
        return Math.max(-15, -2 - (int) ((shape - 10.3) * 1.45));
    }
}
