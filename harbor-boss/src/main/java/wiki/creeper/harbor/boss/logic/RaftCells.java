package wiki.creeper.harbor.boss.logic;

import java.util.function.IntPredicate;

/** One independent sea cell per field encounter, separate from the public summoning sites. */
public final class RaftCells {
    private RaftCells() {}

    private static final int STRIDE = 1536;

    public static int firstFree(int limit, IntPredicate busy) {
        for (int slot = 0; slot < limit; slot++) if (!busy.test(slot)) return slot;
        return -1;
    }

    public static int x(int slot) {
        return (slot + 1) * STRIDE + 8;
    }

    public static int z() {
        return 8;
    }

    public static boolean contains(int slot, double x, double z) {
        return Math.abs(x - x(slot)) <= 32 && Math.abs(z - z()) <= 32;
    }
}
