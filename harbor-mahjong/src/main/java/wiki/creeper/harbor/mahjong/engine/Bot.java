package wiki.creeper.harbor.mahjong.engine;

/**
 * The bot of the original datapack, in Java: discards by shanten → tile acceptance → tile value,
 * folds on a threat (riichi or three open melds) while far from ready, weighing danger with
 * genbutsu, suji and kabe. Calls only along a yaku, riichi on a good or early wait.
 */
final class Bot {

    private Bot() {}

    // ------------------------------------------------------------------ own turn

    static void playTurn(Game g, int s) {
        Seat me = g.seats[s];
        Options.Turn opt = g.turnOptions(s);
        if (opt.tsumo()) {
            g.tsumo(s);
            return;
        }
        if (me.riichi > 0 && g.drawn >= 0) {
            g.discard(s, g.drawn, false);
            return;
        }
        int calls = me.melds.size();
        int sh0 = Shanten.of(me.hand, calls);
        int[] threats = threats(g, s, false);
        if (threats.length == 0) {
            for (int k : opt.kans()) {
                boolean concealed = me.hand[k] == 4;
                me.hand[k] -= concealed ? 4 : 1;
                int sh = Shanten.of(me.hand, calls + (concealed ? 1 : 0));
                me.hand[k] += concealed ? 4 : 1;
                if (sh <= sh0) {
                    g.kan(s, k);
                    return;
                }
            }
        }
        int[] unseen = unseen(g, s);
        int[] danger = danger(g, threats, unseen);
        boolean fold = threats.length > 0 && (sh0 >= 2 || (sh0 == 1 && handValue(g, s) < 2));
        int best = -1;
        long bestKey = Long.MAX_VALUE;
        int bestSh = 9;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (!opt.allowed()[k]) {
                continue;
            }
            me.hand[k]--;
            int sh = Shanten.of(me.hand, calls);
            int accept = acceptance(me.hand, calls, sh, unseen);
            me.hand[k]++;
            long key;
            if (fold) {
                key = (long) danger[k] * 1000 + sh * 100L - accept;
            } else {
                long score = accept * 10L - value(g, s, k) * 2L - danger[k] / 2;
                if (sh >= 2 && isolated(me.hand, k)) {
                    score += 3;
                }
                key = sh * 100000L - score;
            }
            if (key < bestKey) {
                bestKey = key;
                best = k;
                bestSh = sh;
            }
        }
        if (best < 0) {
            best = g.drawn >= 0 ? g.drawn : firstTile(me.hand);
        }
        boolean riichi = false;
        if (bestSh == 0 && g.riichiDiscards(s)[best]) {
            me.hand[best]--;
            boolean[] w = Shanten.waits(me.hand, calls);
            me.hand[best]++;
            int kinds = 0;
            int left = 0;
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (w[k]) {
                    kinds++;
                    left += unseen[k];
                }
            }
            riichi = left > 0 && (kinds >= 2 || g.remaining() >= 21);
        }
        g.discard(s, best, riichi);
    }

    private static int firstTile(int[] hand) {
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (hand[k] > 0) {
                return k;
            }
        }
        return 0;
    }

    /** Unseen copies of the kinds that lower the shanten. */
    private static int acceptance(int[] hand, int calls, int sh, int[] unseen) {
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

    /** How much the bot wants to keep a tile (dora, honor pairs of value). */
    private static int value(Game g, int s, int k) {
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

    private static boolean isolated(int[] hand, int k) {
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

    private static int handValue(Game g, int s) {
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
            if (all[k] >= 3 && yakuhai(g, s, k)) {
                v += 2;
            }
        }
        return v;
    }

    static boolean yakuhai(Game g, int s, int k) {
        return Tiles.dragon(k) || k == Tiles.EAST || k == g.seatWind(s);
    }

    // ------------------------------------------------------------------ danger

    /** Seats that threaten {@code s}: riichi, or (unless riichiOnly) three open melds. */
    private static int[] threats(Game g, int s, boolean riichiOnly) {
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
        return java.util.Arrays.copyOf(out, n);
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

    private static int[] danger(Game g, int[] threats, int[] unseen) {
        int[] d = new int[Tiles.KINDS];
        for (int t : threats) {
            Seat o = g.seats[t];
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (o.discarded[k]) {
                    continue;
                }
                int v;
                if (Tiles.honor(k)) {
                    v = unseen[k] <= 1 ? 5 : unseen[k] == 2 ? 20 : 40;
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

    // ------------------------------------------------------------------ calls

    static int react(Game g, int s, Options.React opt) {
        if (opt.ron()) {
            return Game.CLAIM_RON;
        }
        Seat me = g.seats[s];
        int calls = me.melds.size();
        int sh0 = Shanten.of(me.hand, calls);
        if (threats(g, s, true).length > 0 && sh0 >= 1) {
            return Game.CLAIM_PASS;
        }
        int t = g.lastTile;
        if (opt.pon()) {
            me.hand[t] -= 2;
            int bs = bestAfterCall(me.hand, calls + 1);
            boolean yaku = yakuhai(g, s, t) || yakuPath(g, s, t, -1);
            me.hand[t] += 2;
            if ((yakuhai(g, s, t) && bs <= sh0) || (yaku && bs < sh0)) {
                return Game.CLAIM_PON;
            }
        }
        int bestChi = -1;
        int bestChiSh = sh0;
        for (int start : opt.chi()) {
            removeChi(me.hand, start, t, -1);
            int bs = bestAfterCall(me.hand, calls + 1);
            boolean yaku = yakuPath(g, s, t, start);
            removeChi(me.hand, start, t, 1);
            if (yaku && bs < bestChiSh) {
                bestChiSh = bs;
                bestChi = start;
            }
        }
        return bestChi >= 0 ? Game.CLAIM_CHI + bestChi : Game.CLAIM_PASS;
    }

    private static void removeChi(int[] hand, int start, int taken, int sign) {
        for (int k = start; k < start + 3; k++) {
            if (k != taken) {
                hand[k] += sign;
            }
        }
    }

    /** Best shanten after the discard that follows a call. */
    private static int bestAfterCall(int[] hand, int calls) {
        int best = 9;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (hand[k] == 0) {
                continue;
            }
            hand[k]--;
            best = Math.min(best, Shanten.of(hand, calls));
            hand[k]++;
        }
        return best;
    }

    /**
     * Whether a yaku stays reachable after calling (hand already has the call's tiles removed): a
     * value honor set, all simples, one suit with honors, or many pairs for all triplets.
     */
    private static boolean yakuPath(Game g, int s, int tile, int chiStart) {
        Seat me = g.seats[s];
        int[] all = me.hand.clone();
        for (Meld m : me.melds) {
            m.addTo(all);
        }
        if (chiStart >= 0) {
            all[chiStart]++;
            all[chiStart + 1]++;
            all[chiStart + 2]++;
        } else {
            all[tile] += 3;
        }
        for (int k = 27; k < Tiles.KINDS; k++) {
            if (all[k] >= 2 && yakuhai(g, s, k)) {
                return true;
            }
        }
        int orphans = 0;
        int[] suit = new int[4];
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (Tiles.orphan(k)) {
                orphans += all[k];
            }
            suit[Tiles.suit(k)] += all[k];
        }
        boolean meldsSimple = true;
        for (Meld m : me.melds) {
            int a = m.tile();
            int b = m.type() == Meld.Type.CHI ? a + 2 : a;
            if (!Tiles.simple(a) || !Tiles.simple(b)) {
                meldsSimple = false;
            }
        }
        boolean callSimple =
                chiStart >= 0
                        ? Tiles.simple(chiStart) && Tiles.simple(chiStart + 2)
                        : Tiles.simple(tile);
        if (meldsSimple && callSimple && orphans <= 2) {
            return true;
        }
        int total = suit[0] + suit[1] + suit[2] + suit[3];
        for (int x = 0; x < 3; x++) {
            if (suit[x] + suit[3] >= total - 2) {
                return true;
            }
        }
        if (chiStart < 0) {
            int pairs = 0;
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (all[k] >= 2) {
                    pairs++;
                }
            }
            return pairs >= 5;
        }
        return false;
    }
}
