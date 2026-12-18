package wiki.creeper.harbor.mahjong;

import java.util.ArrayDeque;
import org.jspecify.annotations.Nullable;

/** Buffer short taps between board updates. Holding or releasing a key never moves a tile. */
final class TideKeys {
    static final int UP = 1, LEFT = 2, DOWN = 4, RIGHT = 8, MENU = 16;
    private final ArrayDeque<String> pending = new ArrayDeque<>();
    private int held;

    void reset(int mask) {
        held = mask;
        pending.clear();
    }

    boolean press(int mask) {
        int edge = mask & ~held;
        held = mask;
        if ((edge & MENU) != 0) {
            pending.clear();
            return true;
        }
        if (pending.size() < 4) {
            switch (edge) {
                case UP -> pending.add("up");
                case LEFT -> pending.add("left");
                case DOWN -> pending.add("down");
                case RIGHT -> pending.add("right");
                default -> {}
            }
        }
        return false;
    }

    @Nullable String poll() {
        return pending.poll();
    }
}
