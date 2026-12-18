package wiki.creeper.harbor.mahjong;

import java.util.Arrays;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

/** A solo tide puzzle. Cells store powers of two, zero means water. */
final class TideGame {
    enum Direction {
        LEFT(0, 4, 1),
        UP(0, 1, 4),
        DOWN(12, 1, -4),
        RIGHT(3, 4, -1);
        private final int start;
        private final int row;
        private final int step;

        Direction(int start, int row, int step) {
            this.start = start;
            this.row = row;
            this.step = step;
        }

        int index(int line, int offset) {
            return start + line * row + offset * step;
        }
    }

    private static final int SIZE = 16;
    private static final int VERSION = 1;
    private final RandomGenerator random;
    private final int[] cells = new int[SIZE];
    private final int[] before = new int[SIZE];
    private final int[] destination = new int[SIZE];
    private int score;
    private int best;
    private int oldScore;
    private int turns;
    private int spawn = -1;
    private int merged;
    private boolean spent;
    private boolean animated;
    private int serial;

    TideGame(RandomGenerator random, int @Nullable [] state) {
        this.random = random;
        if (state != null
                && state.length == 38
                && state[0] == VERSION
                && state[1] >= 0
                && state[2] >= state[1]
                && state[3] >= 0
                && state[4] >= 0
                && state[4] <= state[1]
                && Arrays.stream(state, 6, 38).allMatch(v -> v >= 0 && v <= 17)
                && Arrays.stream(state, 6, 22).anyMatch(v -> v > 0)) {
            score = state[1];
            best = state[2];
            turns = state[3];
            oldScore = state[4];
            spent = state[5] != 0;
            System.arraycopy(state, 6, cells, 0, SIZE);
            System.arraycopy(state, 22, before, 0, SIZE);
        } else reset();
    }

    int[] save() {
        int[] data = new int[38];
        data[0] = VERSION;
        data[1] = score;
        data[2] = best;
        data[3] = turns;
        data[4] = oldScore;
        data[5] = spent ? 1 : 0;
        System.arraycopy(cells, 0, data, 6, SIZE);
        System.arraycopy(before, 0, data, 22, SIZE);
        return data;
    }

    void reset() {
        Arrays.fill(cells, 0);
        Arrays.fill(before, 0);
        score = oldScore = turns = 0;
        spent = animated = false;
        spawnTile();
        spawnTile();
        serial++;
    }

    private void spawnTile() {
        int free = 0;
        for (int v : cells) if (v == 0) free++;
        int pick = random.nextInt(free);
        for (int i = 0; i < SIZE; i++) {
            if (cells[i] == 0 && pick-- == 0) {
                cells[i] = random.nextInt(10) == 0 ? 2 : 1;
                spawn = i;
                return;
            }
        }
    }

    boolean move(Direction dir) {
        int[] next = new int[SIZE];
        int[] targets = new int[SIZE];
        int hits = 0;
        int gain = 0;
        for (int line = 0; line < 4; line++) {
            int out = 0;
            for (int j = 0; j < 4; j++) {
                int from = dir.index(line, j);
                int value = cells[from];
                if (value == 0) continue;
                int last = dir.index(line, Math.max(0, out - 1));
                if (out > 0 && next[last] == value && (hits & (1 << last)) == 0) {
                    targets[from] = last;
                    hits |= 1 << last;
                    next[last]++;
                    gain += 1 << next[last];
                } else {
                    int to = dir.index(line, out++);
                    next[to] = value;
                    targets[from] = to;
                }
            }
        }
        if (Arrays.equals(cells, next)) return false;
        System.arraycopy(cells, 0, before, 0, SIZE);
        System.arraycopy(next, 0, cells, 0, SIZE);
        System.arraycopy(targets, 0, destination, 0, SIZE);
        oldScore = score;
        score += gain;
        best = Math.max(best, score);
        merged = hits;
        turns++;
        spawnTile();
        animated = true;
        serial++;
        return true;
    }

    boolean undo() {
        if (!canUndo()) return false;
        System.arraycopy(before, 0, cells, 0, SIZE);
        turns--;
        score = oldScore;
        spent = true;
        animated = false;
        serial++;
        return true;
    }

    boolean canUndo() {
        return !spent && turns > 0;
    }

    boolean over() {
        for (int i = 0; i < SIZE; i++) {
            if (cells[i] == 0
                    || (i % 4 != 3 && cells[i] == cells[i + 1])
                    || (i < 12 && cells[i] == cells[i + 4])) return false;
        }
        return true;
    }

    boolean won() {
        for (int value : cells) if (value >= 11) return true;
        return false;
    }

    int score() {
        return score;
    }

    /** Stop replaying a turn even when the client animation clock stalls. */
    boolean settle() {
        if (!animated) return false;
        animated = false;
        return true;
    }

    /** The camera decoder verifies bytes 338..339 and timestamps changes of byte 1. */
    byte[] frame(int controls) {
        byte[] data = new byte[340];
        data[0] = 73;
        data[1] = (byte) serial;
        data[2] = (byte) (animated ? spawn + 1 : 0);
        data[3] = (byte) ((won() ? 1 : 0) | (over() ? 2 : 0) | (spent ? 4 : 0));
        for (int i = 0; i < 4; i++) {
            data[4 + i] = (byte) (score >>> (8 * i));
            data[8 + i] = (byte) (best >>> (8 * i));
            data[12 + i] = (byte) (turns >>> (8 * i));
        }
        for (int i = 0; i < SIZE; i++) {
            data[16 + i] = (byte) cells[i];
            if (!animated) continue;
            data[32 + i] = (byte) before[i];
            data[48 + i] = (byte) destination[i];
            data[64 + i] = (byte) ((merged >>> i) & 1);
        }
        data[80] = (byte) controls;
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += data[i] & 255;
        data[338] = (byte) sum;
        data[339] = (byte) (sum >>> 8);
        return data;
    }
}
