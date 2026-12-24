package wiki.creeper.harbor.mahjong;

/** Moonlit Pier, 120 BPM. Proposed windows include the client's 50 ms input sampling. */
final class RhythmGame {
    static final int LENGTH = 32000;
    private static final int PERFECT = 78, GOOD = 155;
    private static final String ROUTE =
            "0123021313203120230103212130123021032312031203213012032132012301";
    private static final int[] KEYS = {TideKeys.LEFT, TideKeys.DOWN, TideKeys.UP, TideKeys.RIGHT};
    private final byte[] slots = new byte[128];
    private final int[] flash = {-1000, -1000, -1000, -1000};
    private int held, next = 0, last = -1000, verdict, serial;
    int combo, best, perfect, good, missed;
    boolean finished;

    RhythmGame(int held) {
        this.held = held;
        for (int n = 4; n < 63; n++) {
            int lane = ROUTE.charAt(n) - '0';
            slots[n * 2] = (byte) (lane + 1);
            if (n >= 16 && n % 4 == 2) slots[n * 2 + 1] = (byte) ((lane + 2) % 4 + 1);
        }
    }

    static int time(int slot) {
        return 40 + 250 * slot;
    }

    void advance(int ms) {
        while (next < slots.length && time(next) + GOOD < ms) {
            if (slots[next] != 0) {
                missed++;
                combo = 0;
                last = ms;
                verdict = 3;
                slots[next] = 0;
            }
            next++;
        }
        finished = ms >= LENGTH;
    }

    void press(int mask, int ms) {
        int edges = mask & ~held;
        held = mask;
        advance(ms);
        if (finished || (edges & 15) == 0) return;
        int lane = -1;
        for (int i = 0; i < 4; i++)
            if ((edges & KEYS[i]) != 0) {
                flash[i] = ms;
                lane = i;
            }
        if (ms < time(8) - GOOD || ms > time(125) + GOOD) return;
        last = ms;
        if (Integer.bitCount(edges & 15) == 1) {
            for (int i = next; i < slots.length && time(i) <= ms + GOOD; i++) {
                if (slots[i] != lane + 1) continue;
                slots[i] = 0;
                best = Math.max(best, ++combo);
                if (Math.abs(time(i) - ms) <= PERFECT) {
                    perfect++;
                    verdict = 1;
                } else {
                    good++;
                    verdict = 2;
                }
                return;
            }
        }
        combo = 0;
        verdict = 3;
    }

    int score() {
        return perfect * 1000 + good * 600;
    }

    /** Same board checksum and interpolation clock as Tide. Slot zero means hidden. */
    byte[] frame(int ms, boolean ready) {
        byte[] b = new byte[340];
        b[0] = 74;
        b[1] = (byte) ++serial;
        b[2] = (byte) (ready ? 0 : finished ? 2 : 1);
        b[3] = (byte) (ms - last < 480 ? verdict : 0);
        for (int i = 0; i < 4; i++) {
            b[4 + i] = (byte) (score() >>> (8 * i));
            b[16 + i] = (byte) Math.clamp(23 - (ms - flash[i]) / 10, 0, 23);
        }
        b[8] = (byte) combo;
        b[9] = (byte) best;
        b[10] = (byte) perfect;
        b[11] = (byte) good;
        b[12] = (byte) missed;
        b[13] = (byte) (ms / 10);
        b[14] = (byte) ((ms / 10) >>> 8);
        System.arraycopy(slots, 0, b, 20, slots.length);
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += b[i] & 255;
        b[338] = (byte) sum;
        b[339] = (byte) (sum >>> 8);
        return b;
    }
}
