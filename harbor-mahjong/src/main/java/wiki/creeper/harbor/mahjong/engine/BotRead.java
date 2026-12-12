package wiki.creeper.harbor.mahjong.engine;

import java.util.Arrays;

/** What a bot reads off the table: unseen tiles, threats, danger, hand value. */
final class BotRead {

    private BotRead() {}

    static boolean yakuhai(Game g, int s, int k) {
        return Tiles.dragon(k) || k == g.roundWind() || k == g.seatWind(s);
    }

    /** Seats that threaten {@code s}: riichi, or (unless riichiOnly) three open melds. */
    static int[] threats(Game g, int s, boolean riichiOnly) {
        int[] out = new int[3];
        int n = 0;
        for (int t = 0; t < 4; t++) {
            if (t == s) {
                continue;
            }
            Seat o = g.seats[t];
            if (o.riichi > 0 || (!riichiOnly && o.openMelds() >= 3)) {
                out[n++] = t;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /** 4 − copies visible to {@code s}. */
    static int[] unseen(Game g, int s) {
        int[] seen = g.seats[s].hand.clone();
        for (Seat o : g.seats) {
            for (int e : o.river) {
                if ((e & Seat.RIVER_CALLED) == 0) {
                    seen[e & 63]++;
                }
            }
            for (Meld m : o.melds) {
                m.addTo(seen);
            }
        }
        for (int ind : g.doraIndicators()) {
            seen[ind]++;
        }
        int[] out = new int[Tiles.KINDS];
        for (int k = 0; k < Tiles.KINDS; k++) {
            out[k] = Math.max(0, 4 - seen[k]);
        }
        return out;
    }

    /**
     * Danger of each kind against the threats (0 = safe): genbutsu, suji, kabe, honors by copies
     * left, dealer ×1.5. {@code passed}: also count tiles let through after the riichi as safe (the
     * riichi player is furiten on them).
     */
    static int[] danger(Game g, int[] threats, int[] unseen, boolean passed) {
        int[] d = new int[Tiles.KINDS];
        for (int t : threats) {
            Seat o = g.seats[t];
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (o.discarded[k]) {
                    continue;
                }
                if (passed && o.riichi > 0 && g.lastDiscardAt[k] > o.riichiAt) {
                    continue;
                }
                int v;
                if (Tiles.honor(k)) {
                    v = unseen[k] <= 1 ? 3 : unseen[k] == 2 ? 20 : 40;
                } else {
                    int n = k % 9;
                    v = n == 0 || n == 8 ? 40 : n == 1 || n == 7 ? 60 : 80;
                    boolean suji;
                    if (n <= 2) {
                        suji = o.discarded[k + 3];
                    } else if (n >= 6) {
                        suji = o.discarded[k - 3];
                    } else {
                        suji = o.discarded[k - 3] && o.discarded[k + 3];
                    }
                    if (suji) {
                        v = v * 7 / 20;
                    }
                    if (n > 0 && unseen[k - 1] == 0) {
                        v = v * 6 / 10;
                    }
                    if (n < 8 && unseen[k + 1] == 0) {
                        v = v * 6 / 10;
                    }
                }
                if (t == g.dealer()) {
                    v = v * 3 / 2;
                }
                d[k] += v;
            }
        }
        return d;
    }

    /** How much the bot wants to keep a tile (dora, honor pairs of value). */
    static int keepValue(Game g, int s, int k) {
        int v = 0;
        for (int ind : g.doraIndicators()) {
            if (Tiles.doraOf(ind) == k) {
                v += 3;
            }
        }
        if (yakuhai(g, s, k) && g.seats[s].hand[k] >= 2) {
            v += 4;
        }
        if (Tiles.simple(k)) {
            v += 1;
        }
        return v;
    }

    /** Rough han of the hand: dora, value triplets (pairs count half), riichi when closed. */
    static int handValue(Game g, int s, boolean withRiichi) {
        Seat me = g.seats[s];
        int[] all = me.hand.clone();
        for (Meld m : me.melds) {
            m.addTo(all);
        }
        int v = 0;
        for (int ind : g.doraIndicators()) {
            v += all[Tiles.doraOf(ind)];
        }
        for (int k = 27; k < Tiles.KINDS; k++) {
            if (yakuhai(g, s, k)) {
                v += all[k] >= 3 ? 2 : 0;
            }
        }
        boolean simples = true;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (all[k] > 0 && !Tiles.simple(k)) {
                simples = false;
                break;
            }
        }
        if (simples) {
            v += 1;
        }
        if (withRiichi && me.menzen()) {
            v += 1;
        }
        return v;
    }

    static boolean isolated(int[] hand, int k) {
        if (hand[k] > 1) {
            return false;
        }
        if (Tiles.honor(k)) {
            return true;
        }
        int n = k % 9;
        for (int d = -2; d <= 2; d++) {
            int m = n + d;
            if (d != 0 && m >= 0 && m <= 8 && hand[k + d] > 0) {
                return false;
            }
        }
        return true;
    }

    /** Unseen copies of the kinds that lower the shanten. */
    static int acceptance(int[] hand, int calls, int sh, int[] unseen) {
        int n = 0;
        for (int t = 0; t < Tiles.KINDS; t++) {
            if (unseen[t] <= 0 || hand[t] >= 4) {
                continue;
            }
            hand[t]++;
            if (Shanten.of(hand, calls) < sh) {
                n += unseen[t];
            }
            hand[t]--;
        }
        return n;
    }

    /**
     * One draw deeper (for a 13-tile hand at shanten 1): over every draw that makes it ready, the
     * best number of winning tiles left after the following discard, weighted by copies left.
     */
    static int readyQuality(int[] hand, int calls, int[] unseen) {
        int total = 0;
        for (int t = 0; t < Tiles.KINDS; t++) {
            if (unseen[t] <= 0 || hand[t] >= 4) {
                continue;
            }
            hand[t]++;
            if (Shanten.of(hand, calls) == 0) {
                int best = 0;
                for (int k = 0; k < Tiles.KINDS; k++) {
                    if (hand[k] == 0) {
                        continue;
                    }
                    hand[k]--;
                    if (Shanten.of(hand, calls) == 0) {
                        best = Math.max(best, winningLeft(hand, calls, unseen));
                    }
                    hand[k]++;
                }
                total += unseen[t] * best;
            }
            hand[t]--;
        }
        return total;
    }

    /** Winning tiles left for a ready 13-tile hand. */
    static int winningLeft(int[] hand, int calls, int[] unseen) {
        boolean[] w = Shanten.waits(hand, calls);
        int n = 0;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (w[k]) {
                n += unseen[k];
            }
        }
        return n;
    }
}
