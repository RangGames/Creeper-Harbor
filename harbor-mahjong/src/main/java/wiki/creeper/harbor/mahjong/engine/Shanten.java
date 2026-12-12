package wiki.creeper.harbor.mahjong.engine;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Shanten (tiles away from ready): -1 = complete hand, 0 = ready. Regular hands are split per suit;
 * each suit's best (blocks, partial blocks) table is memoised by its count pattern, so a lookup
 * after warm-up costs a few array reads.
 */
public final class Shanten {

    /** Suit pattern (base 5) → best[pair][blocks] = most partial blocks, -1 = impossible. */
    private static final ConcurrentHashMap<Integer, int[][]> SUITS = new ConcurrentHashMap<>();

    private static final ConcurrentHashMap<Integer, int[][]> HONORS = new ConcurrentHashMap<>();

    private Shanten() {}

    /** Best of regular, seven pairs and thirteen orphans (the last two only without calls). */
    public static int of(int[] counts, int calledMelds) {
        int s = regular(counts, calledMelds);
        if (calledMelds == 0) {
            s = Math.min(s, sevenPairs(counts));
            s = Math.min(s, orphans(counts));
        }
        return s;
    }

    public static int regular(int[] counts, int calledMelds) {
        int[][][] parts = new int[4][][];
        for (int suit = 0; suit < 3; suit++) {
            parts[suit] = suitTable(counts, suit * 9, false);
        }
        parts[3] = suitTable(counts, 27, true);
        // combine: acc[pair][blocks] = most partials
        int[][] acc = parts[0];
        for (int i = 1; i < 4; i++) {
            acc = combine(acc, parts[i]);
        }
        int best = 8;
        for (int p = 0; p < 2; p++) {
            for (int m = 0; m <= 4; m++) {
                int t = acc[p][m];
                if (t < 0) {
                    continue;
                }
                int blocks = Math.min(4, m + calledMelds);
                int partial = Math.min(t, 4 - blocks);
                best = Math.min(best, 8 - 2 * blocks - partial - p);
            }
        }
        return best;
    }

    public static int sevenPairs(int[] counts) {
        int pairs = 0;
        int kinds = 0;
        for (int c : counts) {
            if (c >= 1) {
                kinds++;
            }
            if (c >= 2) {
                pairs++;
            }
        }
        return 6 - pairs + Math.max(0, 7 - kinds);
    }

    public static int orphans(int[] counts) {
        int kinds = 0;
        boolean pair = false;
        for (int k : Tiles.ORPHANS) {
            if (counts[k] >= 1) {
                kinds++;
            }
            if (counts[k] >= 2) {
                pair = true;
            }
        }
        return 13 - kinds - (pair ? 1 : 0);
    }

    private static int[][] combine(int[][] a, int[][] b) {
        int[][] r = {{-1, -1, -1, -1, -1}, {-1, -1, -1, -1, -1}};
        for (int pa = 0; pa < 2; pa++) {
            for (int pb = 0; pa + pb < 2; pb++) {
                for (int ma = 0; ma <= 4; ma++) {
                    if (a[pa][ma] < 0) {
                        continue;
                    }
                    for (int mb = 0; ma + mb <= 4; mb++) {
                        if (b[pb][mb] < 0) {
                            continue;
                        }
                        int t = a[pa][ma] + b[pb][mb];
                        int p = pa + pb;
                        int m = ma + mb;
                        if (t > r[p][m]) {
                            r[p][m] = t;
                        }
                    }
                }
            }
        }
        // more blocks with fewer partials is never worse than fewer blocks: keep both, the
        // final formula picks
        return r;
    }

    private static int[][] suitTable(int[] counts, int base, boolean honor) {
        int n = honor ? 7 : 9;
        int key = 0;
        for (int i = 0; i < n; i++) {
            key = key * 5 + counts[base + i];
        }
        ConcurrentHashMap<Integer, int[][]> memo = honor ? HONORS : SUITS;
        int[][] cached = memo.get(key);
        if (cached != null) {
            return cached;
        }
        int[] c = new int[n];
        System.arraycopy(counts, base, c, 0, n);
        int[][] best = {{-1, -1, -1, -1, -1}, {-1, -1, -1, -1, -1}};
        dfs(c, 0, 0, 0, 0, honor, best);
        memo.put(key, best);
        return best;
    }

    private static void dfs(int[] c, int i, int m, int t, int p, boolean honor, int[][] best) {
        int n = c.length;
        while (i < n && c[i] == 0) {
            i++;
        }
        if (i == n) {
            int mm = Math.min(m, 4);
            if (t > best[p][mm]) {
                best[p][mm] = t;
            }
            return;
        }
        if (c[i] >= 3) {
            c[i] -= 3;
            dfs(c, i, m + 1, t, p, honor, best);
            c[i] += 3;
        }
        if (!honor && i <= n - 3 && c[i + 1] > 0 && c[i + 2] > 0) {
            c[i]--;
            c[i + 1]--;
            c[i + 2]--;
            dfs(c, i, m + 1, t, p, honor, best);
            c[i]++;
            c[i + 1]++;
            c[i + 2]++;
        }
        if (c[i] >= 2) {
            c[i] -= 2;
            if (p == 0) {
                dfs(c, i, m, t, 1, honor, best);
            }
            dfs(c, i, m, t + 1, p, honor, best);
            c[i] += 2;
        }
        if (!honor && i <= n - 2 && c[i + 1] > 0) {
            c[i]--;
            c[i + 1]--;
            dfs(c, i, m, t + 1, p, honor, best);
            c[i]++;
            c[i + 1]++;
        }
        if (!honor && i <= n - 3 && c[i + 2] > 0) {
            c[i]--;
            c[i + 2]--;
            dfs(c, i, m, t + 1, p, honor, best);
            c[i]++;
            c[i + 2]++;
        }
        c[i]--;
        dfs(c, i, m, t, p, honor, best);
        c[i]++;
    }

    /** Kinds that complete the hand (it must be ready: 13 - 3 * calls tiles). */
    public static boolean[] waits(int[] counts, int calledMelds) {
        boolean[] w = new boolean[Tiles.KINDS];
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (counts[k] >= 4) {
                continue;
            }
            counts[k]++;
            w[k] = of(counts, calledMelds) == -1;
            counts[k]--;
        }
        return w;
    }

    public static boolean any(boolean[] w) {
        for (boolean b : w) {
            if (b) {
                return true;
            }
        }
        return false;
    }
}
