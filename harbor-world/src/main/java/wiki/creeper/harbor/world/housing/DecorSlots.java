package wiki.creeper.harbor.world.housing;

import java.util.Arrays;

/** Match all original positions before allocating fallback storage slots. */
final class DecorSlots {
    private DecorSlots() {}

    static int[] plan(boolean[] carried, boolean[] occupied, int storageSize) {
        int[] targets = new int[carried.length];
        Arrays.fill(targets, -1);
        boolean[] used = occupied.clone();
        for (int i = 0; i < carried.length; i++) {
            if (carried[i] && i < used.length && !used[i]) {
                used[i] = true;
                targets[i] = i;
            }
        }
        int next = 0;
        for (int i = 0; i < carried.length; i++) {
            if (!carried[i] || targets[i] >= 0) continue;
            while (next < storageSize && used[next]) next++;
            if (next == storageSize) break;
            targets[i] = next++;
        }
        return targets;
    }
}
