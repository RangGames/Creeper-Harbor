package wiki.creeper.harbor.mahjong;

import java.util.Arrays;
import java.util.List;

/** Independent hit clock and visual clock. Proposed windows include client input sampling. */
final class RhythmGame {
    private static final int[] KEYS = {TideKeys.LEFT, TideKeys.DOWN, TideKeys.UP, TideKeys.RIGHT};
    private static final int[] PERFECT = {100, 78, 61}, GOOD = {190, 155, 120};
    private final int[] flash = {-1000, -1000, -1000, -1000};
    private final List<RhythmTrack.Note> notes;
    private final int[] burstTime = new int[4], burstKind = new int[4];
    private int beatStart;
    private int next, last = -1000, verdict;
    int combo, best, perfect, good, missed;
    boolean finished;
    final RhythmTrack track;
    final int level;

    RhythmGame(RhythmTrack track, int level) {
        this.track = track;
        this.level = level;
        notes = track.notes().stream().filter(n -> n.level() <= level).toList();
    }

    static int selection(int current, int edge, int prev, int next, int count) {
        return Math.floorMod(
                current + ((edge & next) != 0 ? 1 : 0) - ((edge & prev) != 0 ? 1 : 0), count);
    }

    void advance(int ms) {
        while (next < notes.size() && notes.get(next).time() + GOOD[level] < ms) {
            missed++;
            combo = 0;
            last = ms;
            verdict = 3;
            next++;
        }
        finished = ms >= track.length();
    }

    void press(int edges, int ms, int visualMs) {
        advance(ms);
        edges &= 15;
        if (finished || edges == 0 || Integer.bitCount(edges) > 2) return;
        for (int i = 0; i < 4; i++) {
            if ((edges & KEYS[i]) != 0) flash[i] = visualMs;
        }
        // Two rising edges can share one client tick. Score only the nearest eligible note.
        int match = -1, distance = GOOD[level] + 1;
        for (int i = next; i < notes.size() && notes.get(i).time() <= ms + GOOD[level]; i++) {
            var n = notes.get(i);
            int delta = Math.abs(n.time() - ms);
            if ((edges & KEYS[n.lane()]) != 0 && delta < distance) {
                match = i;
                distance = delta;
            }
        }
        // An extra key has no verdict. Only an unplayed note can break a streak.
        if (match < 0) return;
        if (match > next) {
            missed += match - next;
            combo = 0;
        }
        next = match + 1;
        best = Math.max(best, ++combo);
        last = visualMs;
        if (distance <= PERFECT[level]) {
            perfect++;
            verdict = 1;
        } else {
            good++;
            verdict = 2;
        }
        int lane = notes.get(match).lane();
        burstTime[lane] = visualMs;
        burstKind[lane] = verdict;
    }

    int score() {
        return perfect * 1000 + good * 600;
    }

    private static void put(byte[] b, int i, int v) {
        b[i] = (byte) v;
        b[i + 1] = (byte) (v >>> 8);
    }

    static final int FRAME_SIZE = 340;

    void frame(int ms, boolean ready, int serial, byte[] b) {
        Arrays.fill(b, (byte) 0);
        b[0] = 74;
        b[1] = (byte) serial;
        b[2] = (byte) (ready ? 0 : finished ? 2 : 1);
        b[3] = (byte) (ms - last < 480 ? verdict : 0);
        for (int i = 0; i < 4; i++) {
            put(b, 176 + 3 * i, burstTime[i] / 10);
            b[178 + 3 * i] = (byte) burstKind[i];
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
            int slot = 32 + 3 * ((n.time() / 100) % 48);
            put(b, slot, n.time() / 10);
            b[slot + 2] = (byte) (n.lane() + 1);
        }
        // The backing beat stays visible after a hit and on lower difficulties.
        var all = track.notes();
        while (beatStart < all.size() && all.get(beatStart).time() < ms - 800) beatStart++;
        for (int i = beatStart; !ready && i < all.size(); i++) {
            var n = all.get(i);
            if (n.time() > ms + 3600) break;
            if (n.level() > 1) continue;
            put(b, 188 + 2 * ((n.time() / 100) % 48), n.time() / 10);
            if (n.time() <= ms) put(b, 284, n.time() / 10);
        }
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += b[i] & 255;
        put(b, 338, sum);
    }
}
