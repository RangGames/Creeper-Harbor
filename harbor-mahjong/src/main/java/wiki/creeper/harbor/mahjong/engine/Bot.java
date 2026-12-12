package wiki.creeper.harbor.mahjong.engine;

import java.util.Random;
import org.jspecify.annotations.Nullable;

/**
 * Bots at three levels ({@link BotLevel}). NORMAL is the bot of the original datapack: discards by
 * shanten → tile acceptance → tile value, folds on a threat (riichi or three open melds) while far
 * from ready, weighing danger with genbutsu, suji and kabe. EASY plays for speed with mistakes and
 * never folds. HARD also looks a draw ahead for good waits, waits on the most tiles left, knows the
 * tiles a riichi player let through and weighs danger even while pushing. Calls are in {@link
 * BotCalls}.
 */
final class Bot {

    /** EASY: chance of a careless discard (proposed value). */
    private static final double EASY_SLIP = 0.2;

    private Bot() {}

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
        BotLevel level = g.levels[s];
        // nine terminals: take the draw unless the hand is close to thirteen orphans
        if (g.canNineTerminals(s) && (level == BotLevel.EASY || Game.orphanKinds(me.hand) < 11)) {
            var _ = g.declareNineTerminals(s);
            return;
        }
        int calls = me.melds.size();
        int sh0 = Shanten.of(me.hand, calls);
        int[] threats = level == BotLevel.EASY ? new int[0] : BotRead.threats(g, s, false);
        if (threats.length == 0 && tryKan(g, s, opt, sh0, level)) {
            return;
        }
        int[] unseen = BotRead.unseen(g, s);
        int best =
                switch (level) {
                    case EASY -> easyDiscard(g, s, opt, calls);
                    case NORMAL -> normalDiscard(g, s, opt, calls, sh0, threats, unseen);
                    case HARD -> hardDiscard(g, s, opt, calls, sh0, threats, unseen);
                };
        if (best < 0) {
            best = g.drawn >= 0 ? g.drawn : firstTile(me.hand);
        }
        g.discard(s, best, wantsRiichi(g, s, best, calls, unseen, level));
    }

    /**
     * Coach for a human: the discard the HARD bot would make, with the shanten and the tile
     * acceptance after it; null when it is not their turn to discard.
     */
    static int @Nullable [] advise(Game g, int s) {
        Seat me = g.seats[s];
        if (g.phase != Game.TURN || g.cur != s || me.riichi > 0) {
            return null;
        }
        Options.Turn opt = g.turnOptions(s);
        int calls = me.melds.size();
        int sh0 = Shanten.of(me.hand, calls);
        int[] threats = BotRead.threats(g, s, false);
        int[] unseen = BotRead.unseen(g, s);
        int best = hardDiscard(g, s, opt, calls, sh0, threats, unseen);
        if (best < 0) {
            return null;
        }
        me.hand[best]--;
        int sh = Shanten.of(me.hand, calls);
        int accept =
                sh == 0
                        ? BotRead.winningLeft(me.hand, calls, unseen)
                        : BotRead.acceptance(me.hand, calls, sh, unseen);
        me.hand[best]++;
        return new int[] {best, sh, accept};
    }

    private static boolean tryKan(Game g, int s, Options.Turn opt, int sh0, BotLevel level) {
        Seat me = g.seats[s];
        int calls = me.melds.size();
        for (int k : opt.kans()) {
            boolean concealed = me.hand[k] == 4;
            me.hand[k] -= concealed ? 4 : 1;
            int sh = Shanten.of(me.hand, calls + (concealed ? 1 : 0));
            me.hand[k] += concealed ? 4 : 1;
            boolean ok = level == BotLevel.EASY ? sh <= sh0 + 1 : sh <= sh0;
            if (ok) {
                g.kan(s, k);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ discards

    /** Lowest shanten only (no tile efficiency), and now and then a careless tile. */
    private static int easyDiscard(Game g, int s, Options.Turn opt, int calls) {
        Seat me = g.seats[s];
        Random rng = g.rng;
        int[] cand = new int[Tiles.KINDS];
        int n = 0;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (opt.allowed()[k]) {
                cand[n++] = k;
            }
        }
        if (n == 0) {
            return -1;
        }
        if (rng.nextDouble() < EASY_SLIP) {
            return cand[rng.nextInt(n)];
        }
        int best = -1;
        int bestSh = 99;
        int ties = 0;
        for (int i = 0; i < n; i++) {
            int k = cand[i];
            me.hand[k]--;
            int sh = Shanten.of(me.hand, calls);
            me.hand[k]++;
            if (sh < bestSh) {
                bestSh = sh;
                best = k;
                ties = 1;
            } else if (sh == bestSh && rng.nextInt(++ties) == 0) {
                best = k;
            }
        }
        return best;
    }

    private static int normalDiscard(
            Game g, int s, Options.Turn opt, int calls, int sh0, int[] threats, int[] unseen) {
        Seat me = g.seats[s];
        int[] danger = BotRead.danger(g, threats, unseen, false);
        boolean fold =
                threats.length > 0
                        && (sh0 >= 2 || (sh0 == 1 && BotRead.handValue(g, s, false) < 2));
        int best = -1;
        long bestKey = Long.MAX_VALUE;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (!opt.allowed()[k]) {
                continue;
            }
            me.hand[k]--;
            int sh = Shanten.of(me.hand, calls);
            int accept = BotRead.acceptance(me.hand, calls, sh, unseen);
            me.hand[k]++;
            long key;
            if (fold) {
                key = (long) danger[k] * 1000 + sh * 100L - accept;
            } else {
                long score = accept * 10L - BotRead.keepValue(g, s, k) * 2L - danger[k] / 2;
                if (sh >= 2 && BotRead.isolated(me.hand, k)) {
                    score += 3;
                }
                key = sh * 100000L - score;
            }
            if (key < bestKey) {
                bestKey = key;
                best = k;
            }
        }
        return best;
    }

    /** Candidates of the efficiency pass that get the deeper look. */
    private static final int HARD_DEEP = 3;

    private static int hardDiscard(
            Game g, int s, Options.Turn opt, int calls, int sh0, int[] threats, int[] unseen) {
        Seat me = g.seats[s];
        int[] danger = BotRead.danger(g, threats, unseen, true);
        int value = BotRead.handValue(g, s, true);
        boolean fold = false;
        if (threats.length > 0) {
            // simple rule measured best in self-play: fold far from ready or on a cheap 1-shanten
            fold = sh0 >= 2 || (sh0 == 1 && value < 2);
        }
        int[] keys = new int[Tiles.KINDS];
        long[] score = new long[Tiles.KINDS];
        int[] shOf = new int[Tiles.KINDS];
        int best = -1;
        long bestKey = Long.MAX_VALUE;
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (!opt.allowed()[k]) {
                continue;
            }
            me.hand[k]--;
            int sh = Shanten.of(me.hand, calls);
            int accept = BotRead.acceptance(me.hand, calls, sh, unseen);
            int waitsLeft = sh == 0 ? BotRead.winningLeft(me.hand, calls, unseen) : 0;
            me.hand[k]++;
            shOf[k] = sh;
            long sc;
            if (fold) {
                sc = -((long) danger[k] * 1000 + sh * 100L - accept);
            } else {
                // ready: winning tiles left count most; otherwise acceptance
                sc =
                        (sh == 0 ? waitsLeft * 40L : accept * 10L)
                                - BotRead.keepValue(g, s, k) * 2L
                                - danger[k] * (threats.length > 0 ? 2L : 0L);
                if (sh >= 2 && BotRead.isolated(me.hand, k)) {
                    sc += 6;
                }
                sc -= sh * 100000L;
            }
            score[k] = sc;
            keys[k] = 1;
            if (-sc < bestKey) {
                bestKey = -sc;
                best = k;
            }
        }
        // one draw deeper for the best few at shanten 1: prefer shapes that become good waits
        if (!fold && best >= 0 && shOf[best] == 1) {
            int[] top = topCandidates(score, keys, shOf, 1, HARD_DEEP);
            long bestDeep = Long.MIN_VALUE;
            for (int k : top) {
                if (k < 0) {
                    continue;
                }
                me.hand[k]--;
                long deep = BotRead.readyQuality(me.hand, calls, unseen);
                me.hand[k]++;
                deep = deep * 4 + score[k] + 100000L;
                if (deep > bestDeep) {
                    bestDeep = deep;
                    best = k;
                }
            }
        }
        return best;
    }

    private static int[] topCandidates(long[] score, int[] used, int[] shOf, int sh, int n) {
        int[] out = new int[n];
        java.util.Arrays.fill(out, -1);
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (used[k] == 0 || shOf[k] != sh) {
                continue;
            }
            for (int i = 0; i < n; i++) {
                if (out[i] < 0 || score[k] > score[out[i]]) {
                    System.arraycopy(out, i, out, i + 1, n - i - 1);
                    out[i] = k;
                    break;
                }
            }
        }
        return out;
    }

    private static int firstTile(int[] hand) {
        for (int k = 0; k < Tiles.KINDS; k++) {
            if (hand[k] > 0) {
                return k;
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------ riichi

    private static boolean wantsRiichi(
            Game g, int s, int discard, int calls, int[] unseen, BotLevel level) {
        if (!g.riichiDiscards(s)[discard]) {
            return false;
        }
        Seat me = g.seats[s];
        me.hand[discard]--;
        try {
            boolean[] w = Shanten.waits(me.hand, calls);
            int kinds = 0;
            int left = 0;
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (w[k]) {
                    kinds++;
                    left += unseen[k];
                }
            }
            return switch (level) {
                case EASY -> true;
                case NORMAL -> left > 0 && (kinds >= 2 || g.remaining() >= 21);
                case HARD -> hardRiichi(left);
            };
        } finally {
            me.hand[discard]++;
        }
    }

    /** HARD: riichi any live wait (always riichi measured better than staying silent). */
    private static boolean hardRiichi(int left) {
        return left > 0;
    }
}
