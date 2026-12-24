package wiki.creeper.harbor.mahjong;

import java.util.List;

/** Independent hit clock and visual clock. Proposed windows include client input sampling. */
final class RhythmGame {
    private static final int[] KEYS = {TideKeys.LEFT, TideKeys.DOWN, TideKeys.UP, TideKeys.RIGHT};
    private static final int[] PERFECT = {100, 78, 61}, GOOD = {190, 155, 120};
    private final int[] flash = {-1000, -1000, -1000, -1000};
    private final List<RhythmTrack.Note> notes;
    private final boolean[] hit;
    private int next, last = -1000, verdict;
    int combo, best, perfect, good, missed;
    boolean finished;
    final RhythmTrack track;
    final int level;

    RhythmGame(RhythmTrack track, int level) {
        this.track = track;
        this.level = level;
        notes = track.notes().stream().filter(n -> n.level() <= level).toList();
        hit = new boolean[notes.size()];
    }

    static int selection(int current, int edge, int prev, int next, int count) {
        return Math.floorMod(
                current + ((edge & next) != 0 ? 1 : 0) - ((edge & prev) != 0 ? 1 : 0), count);
    }

    void advance(int ms) {
        while (next < notes.size() && notes.get(next).time() + GOOD[level] < ms) {
            if (!hit[next]) {
                missed++;
                combo = 0;
                last = ms;
                verdict = 3;
            }
            next++;
        }
        finished = ms >= track.length();
    }

    void press(int edges, int ms) {
        advance(ms);
        edges &= 15;
        if (finished || edges == 0) return;
        int lane = -1;
        for (int i = 0; i < 4; i++)
            if ((edges & KEYS[i]) != 0) {
                flash[i] = ms;
                lane = i;
            }
        if (ms < notes.getFirst().time() - GOOD[level] || ms > notes.getLast().time() + GOOD[level])
            return;
        last = ms;
        if (Integer.bitCount(edges) == 1) {
            for (int i = next; i < notes.size() && notes.get(i).time() <= ms + GOOD[level]; i++) {
                var n = notes.get(i);
                if (hit[i] || n.lane() != lane) continue;
                hit[i] = true;
                best = Math.max(best, ++combo);
                if (Math.abs(n.time() - ms) <= PERFECT[level]) {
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

    private static void put(byte[] b, int i, int v) {
        b[i] = (byte) v;
        b[i + 1] = (byte) (v >>> 8);
    }

    byte[] frame(int ms, boolean ready, int serial) {
        byte[] b = new byte[340];
        b[0] = 74;
        b[1] = (byte) serial;
        b[2] = (byte) (ready ? 0 : finished ? 2 : 1);
        b[3] = (byte) (ms - last < 480 ? verdict : 0);
        for (int i = 0; i < 4; i++) {
            b[4 + i] = (byte) (score() >>> (8 * i));
            b[16 + i] = (byte) Math.clamp(23 - (ms - flash[i]) / 10, 0, 23);
        }
        put(b, 8, combo);
        put(b, 10, best);
        put(b, 12, perfect);
        put(b, 14, good);
        put(b, 20, missed);
        put(b, 22, ms / 10);
        put(b, 24, track.length() / 10);
        b[26] = (byte) track.index();
        b[27] = (byte) level;
        // Absolute timestamps in a 4.8-second ring. A note stays in one cell until consumed.
        for (int i = next; !ready && i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.time() > ms + 3600) break;
            if (hit[i]) continue;
            int slot = 32 + 3 * ((n.time() / 100) % 48);
            put(b, slot, n.time() / 10);
            b[slot + 2] = (byte) (n.lane() + 1);
        }
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += b[i] & 255;
        put(b, 338, sum);
        return b;
    }
}
