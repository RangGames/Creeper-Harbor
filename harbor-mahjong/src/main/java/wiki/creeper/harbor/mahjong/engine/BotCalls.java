package wiki.creeper.harbor.mahjong.engine;

/**
 * Bots answering a discard: ron always; pon/kan/chi by level. EASY calls whatever does not slow the
 * hand (even without a yaku, so it can get stuck). NORMAL calls along a yaku (the original). HARD
 * calls a yaku path only while the hand is not too far away.
 */
final class BotCalls {

    private BotCalls() {}

    static int react(Game g, int s, Options.React opt) {
        if (opt.ron()) {
            return Game.CLAIM_RON;
        }
        Seat me = g.seats[s];
        BotLevel level = g.levels[s];
        int calls = me.melds.size();
        int sh0 = Shanten.of(me.hand, calls);
        if (level != BotLevel.EASY && BotRead.threats(g, s, true).length > 0 && sh0 >= 1) {
            return Game.CLAIM_PASS;
        }
        int t = g.lastTile;
        if (opt.pon()) {
            me.hand[t] -= 2;
            int bs = bestAfterCall(me.hand, calls + 1);
            boolean value = BotRead.yakuhai(g, s, t);
            boolean yaku = value || yakuPath(g, s, t, -1);
            me.hand[t] += 2;
            boolean take =
                    switch (level) {
                        case EASY -> bs <= sh0;
                        case NORMAL -> (value && bs <= sh0) || (yaku && bs < sh0);
                        case HARD -> (value && bs <= sh0) || (yaku && bs < sh0 && sh0 <= 3);
                    };
            if (take) {
                return Game.CLAIM_PON;
            }
        }
        int bestChi = -1;
        int bestChiSh = sh0;
        for (int start : opt.chi()) {
            removeChi(me.hand, start, t, -1);
            int bs = bestAfterCall(me.hand, calls + 1);
            boolean yaku = level == BotLevel.EASY || yakuPath(g, s, t, start);
            removeChi(me.hand, start, t, 1);
            boolean better = level == BotLevel.EASY ? bs <= bestChiSh : bs < bestChiSh;
            if (yaku && better && (bestChi < 0 || bs < bestChiSh)) {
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
            if (all[k] >= 2 && BotRead.yakuhai(g, s, k)) {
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
        if (g.rules.kuitan() && meldsSimple && callSimple && orphans <= 2) {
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
