package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Finds the best scoring of a complete hand: every split into sets and every place the winning tile
 * could sit is tried and the highest base points (then han) kept. Rules follow the original
 * datapack: open tanyao, counted yakuman at 13 han, yakuman stack; double yakuman and renhou by
 * context.
 */
public final class Scorer {

    private Scorer() {}

    /** A set of the final hand. */
    private record Set3(int kind, int tile, boolean concealed) {
        static final int SEQ = 0;
        static final int TRIPLET = 1;
        static final int KAN = 2;

        boolean triplet() {
            return kind != SEQ;
        }

        boolean hasOrphan() {
            return kind == SEQ
                    ? Tiles.terminal(tile) || Tiles.terminal(tile + 2)
                    : Tiles.orphan(tile);
        }
    }

    private record Candidate(int han, int fu, int yakuman, long bits) {}

    /**
     * @param concealed the closed tiles including the winning tile
     * @param melds calls and concealed kans
     * @return the score, or null when the hand is not complete or has no yaku
     */
    public static @Nullable ScoreResult score(
            int[] concealed, List<Meld> melds, int winTile, WinContext ctx) {
        if (Shanten.of(concealed, melds.size()) != -1) {
            return null;
        }
        int[] all = concealed.clone();
        for (Meld m : melds) {
            m.addTo(all);
        }
        boolean menzen = melds.stream().noneMatch(Meld::open);
        List<Candidate> cands = new ArrayList<>();
        if (melds.isEmpty() && Shanten.orphans(concealed) == -1) {
            long bits = 1L << Yaku.KOKUSHI;
            bits |= heavenBits(ctx);
            cands.add(new Candidate(13, 0, Long.bitCount(bits), bits));
        }
        if (melds.isEmpty() && sevenPairs(concealed)) {
            cands.add(sevenPairsCandidate(all, ctx));
        }
        regular(concealed, melds, winTile, ctx, all, menzen, cands);
        ScoreResult best = null;
        int dora = ctx.aka();
        for (int ind : ctx.doraIndicators()) {
            dora += all[Tiles.doraOf(ind)];
        }
        int ura = 0;
        if (ctx.riichi() > 0) {
            for (int ind : ctx.uraIndicators()) {
                ura += all[Tiles.doraOf(ind)];
            }
        }
        for (Candidate c : cands) {
            ScoreResult r;
            if (c.yakuman() > 0) {
                int ym =
                        c.yakuman()
                                + (ctx.doubleYakuman()
                                        ? DoubleYakuman.extra(c.bits(), concealed, winTile)
                                        : 0);
                r = new ScoreResult(13, 0, ym, c.bits(), 0, 0, 8000 * ym);
            } else {
                if (c.han() <= 0) {
                    continue;
                }
                int han = c.han() + dora + ura;
                r =
                        new ScoreResult(
                                han,
                                c.fu(),
                                0,
                                c.bits(),
                                dora,
                                ura,
                                ScoreResult.basePoints(han, c.fu(), 0));
            }
            if (best == null
                    || r.basePoints() > best.basePoints()
                    || (r.basePoints() == best.basePoints() && r.han() > best.han())
                    || (r.basePoints() == best.basePoints()
                            && r.han() == best.han()
                            && r.fu() > best.fu())) {
                best = r;
            }
        }
        return best;
    }

    private static boolean sevenPairs(int[] c) {
        int pairs = 0;
        for (int n : c) {
            if (n == 2) {
                pairs++;
            } else if (n != 0) {
                return false;
            }
        }
        return pairs == 7;
    }

    private static long heavenBits(WinContext ctx) {
        long bits = 0;
        if (ctx.tenhou()) {
            bits |= 1L << Yaku.TENHOU;
        }
        if (ctx.chiihou()) {
            bits |= 1L << Yaku.CHIIHOU;
        }
        if (ctx.renhou()) {
            bits |= 1L << Yaku.RENHOU;
        }
        return bits;
    }

    /** Riichi, ippatsu, menzen tsumo, last tile, rinshan, chankan. */
    private static long situational(WinContext ctx, boolean menzen, int[] han) {
        long bits = 0;
        if (ctx.riichi() == 2) {
            bits |= 1L << Yaku.DOUBLE_RIICHI;
            han[0] += 2;
        } else if (ctx.riichi() == 1) {
            bits |= 1L << Yaku.RIICHI;
            han[0] += 1;
        }
        if (ctx.riichi() > 0 && ctx.ippatsu()) {
            bits |= 1L << Yaku.IPPATSU;
            han[0]++;
        }
        if (ctx.tsumo() && menzen) {
            bits |= 1L << Yaku.MENZEN_TSUMO;
            han[0]++;
        }
        if (ctx.haitei()) {
            bits |= 1L << Yaku.HAITEI;
            han[0]++;
        }
        if (ctx.houtei()) {
            bits |= 1L << Yaku.HOUTEI;
            han[0]++;
        }
        if (ctx.rinshan()) {
            bits |= 1L << Yaku.RINSHAN;
            han[0]++;
        }
        if (ctx.chankan()) {
            bits |= 1L << Yaku.CHANKAN;
            han[0]++;
        }
        return bits;
    }

    /** Whole-hand flags shared by every split. */
    private record Colors(
            boolean simple,
            boolean honors,
            boolean green,
            boolean terminals,
            boolean orphans,
            int suits,
            boolean hasHonor) {

        static Colors of(int[] all) {
            boolean simple = true;
            boolean honors = true;
            boolean green = true;
            boolean terminals = true;
            boolean orphans = true;
            boolean hasHonor = false;
            boolean[] suit = new boolean[3];
            for (int k = 0; k < Tiles.KINDS; k++) {
                if (all[k] == 0) {
                    continue;
                }
                if (!Tiles.simple(k)) {
                    simple = false;
                }
                if (!Tiles.honor(k)) {
                    honors = false;
                    suit[Tiles.suit(k)] = true;
                } else {
                    hasHonor = true;
                }
                if (!Tiles.green(k)) {
                    green = false;
                }
                if (!Tiles.terminal(k)) {
                    terminals = false;
                }
                if (!Tiles.orphan(k)) {
                    orphans = false;
                }
            }
            int suits = (suit[0] ? 1 : 0) + (suit[1] ? 1 : 0) + (suit[2] ? 1 : 0);
            return new Colors(simple, honors, green, terminals, orphans, suits, hasHonor);
        }
    }

    /** Han for tanyao, honroutou, honitsu, chinitsu (shared by seven pairs and regular). */
    private static long colorYaku(Colors col, boolean menzen, int[] han) {
        long bits = 0;
        if (col.simple()) {
            bits |= 1L << Yaku.TANYAO;
            han[0]++;
        }
        if (col.orphans() && !col.honors() && !col.terminals()) {
            bits |= 1L << Yaku.HONROUTOU;
            han[0] += 2;
        }
        if (col.suits() == 1 && col.hasHonor()) {
            bits |= 1L << Yaku.HONITSU;
            han[0] += menzen ? 3 : 2;
        } else if (col.suits() == 1) {
            bits |= 1L << Yaku.CHINITSU;
            han[0] += menzen ? 6 : 5;
        }
        return bits;
    }

    private static Candidate sevenPairsCandidate(int[] all, WinContext ctx) {
        Colors col = Colors.of(all);
        long ym = heavenBits(ctx);
        if (col.honors()) {
            ym |= 1L << Yaku.TSUUIISOU;
        }
        if (ym != 0) {
            return new Candidate(13, 0, Long.bitCount(ym), ym);
        }
        int[] han = {2};
        long bits = 1L << Yaku.CHIITOITSU;
        bits |= situational(ctx, true, han);
        bits |= colorYaku(col, true, han);
        return new Candidate(han[0], 25, 0, bits);
    }

    // ------------------------------------------------------------------ regular hands

    private static void regular(
            int[] concealed,
            List<Meld> melds,
            int winTile,
            WinContext ctx,
            int[] all,
            boolean menzen,
            List<Candidate> out) {
        int need = 4 - melds.size();
        Colors col = Colors.of(all);
        int[] c = concealed.clone();
        for (int pair = 0; pair < Tiles.KINDS; pair++) {
            if (c[pair] < 2) {
                continue;
            }
            c[pair] -= 2;
            List<List<int[]>> splits = new ArrayList<>();
            split(c, 0, need, new ArrayList<>(), splits);
            c[pair] += 2;
            for (List<int[]> blocks : splits) {
                // spot -1 = the pair (single wait), otherwise the block index
                if (pair == winTile) {
                    out.add(evaluate(pair, blocks, -1, melds, winTile, ctx, col, menzen));
                }
                for (int i = 0; i < blocks.size(); i++) {
                    int[] b = blocks.get(i);
                    boolean contains =
                            b[0] == Set3.SEQ
                                    ? winTile >= b[1] && winTile <= b[1] + 2
                                    : winTile == b[1];
                    if (contains) {
                        out.add(evaluate(pair, blocks, i, melds, winTile, ctx, col, menzen));
                    }
                }
            }
        }
    }

    /** All ways to split the counts into {@code need} sets ({kind, tile} arrays). */
    private static void split(int[] c, int from, int need, List<int[]> cur, List<List<int[]>> out) {
        int i = from;
        while (i < Tiles.KINDS && c[i] == 0) {
            i++;
        }
        if (i == Tiles.KINDS) {
            if (cur.size() == need) {
                out.add(List.copyOf(cur));
            }
            return;
        }
        if (cur.size() >= need) {
            return;
        }
        if (c[i] >= 3) {
            c[i] -= 3;
            cur.add(new int[] {Set3.TRIPLET, i});
            split(c, i, need, cur, out);
            cur.removeLast();
            c[i] += 3;
        }
        if (i < 27 && i % 9 <= 6 && c[i + 1] > 0 && c[i + 2] > 0) {
            c[i]--;
            c[i + 1]--;
            c[i + 2]--;
            cur.add(new int[] {Set3.SEQ, i});
            split(c, i, need, cur, out);
            cur.removeLast();
            c[i]++;
            c[i + 1]++;
            c[i + 2]++;
        }
    }

    private static Candidate evaluate(
            int pair,
            List<int[]> blocks,
            int spot,
            List<Meld> melds,
            int win,
            WinContext ctx,
            Colors col,
            boolean menzen) {
        List<Set3> sets = new ArrayList<>(4);
        for (int i = 0; i < blocks.size(); i++) {
            int[] b = blocks.get(i);
            boolean concealed = !(b[0] == Set3.TRIPLET && i == spot && !ctx.tsumo());
            sets.add(new Set3(b[0], b[1], concealed));
        }
        for (Meld m : melds) {
            int kind =
                    switch (m.type()) {
                        case CHI -> Set3.SEQ;
                        case PON -> Set3.TRIPLET;
                        case OPEN_KAN, CONCEALED_KAN -> Set3.KAN;
                    };
            sets.add(new Set3(kind, m.tile(), !m.open()));
        }
        // wait: 0 two-sided, 1 closed / edge, 2 single, 3 double pon
        int wait;
        if (spot < 0) {
            wait = 2;
        } else {
            int[] b = blocks.get(spot);
            if (b[0] != Set3.SEQ) {
                wait = 3;
            } else {
                int pos = win - b[1];
                int n = b[1] % 9;
                wait = pos == 1 || (pos == 0 && n == 6) || (pos == 2 && n == 0) ? 1 : 0;
            }
        }
        int triplets = 0;
        int concealedTriplets = 0;
        int kans = 0;
        int dragons = 0;
        int winds = 0;
        for (Set3 s : sets) {
            if (s.triplet()) {
                triplets++;
                if (s.concealed()) {
                    concealedTriplets++;
                }
                if (Tiles.dragon(s.tile())) {
                    dragons++;
                }
                if (Tiles.wind(s.tile())) {
                    winds++;
                }
            }
            if (s.kind() == Set3.KAN) {
                kans++;
            }
        }
        // ---- yakuman
        long ym = heavenBits(ctx);
        if (concealedTriplets == 4) {
            ym |= 1L << Yaku.SUUANKOU;
        }
        if (dragons == 3) {
            ym |= 1L << Yaku.DAISANGEN;
        }
        if (winds == 4) {
            ym |= 1L << Yaku.DAISUUSHII;
        } else if (winds == 3 && Tiles.wind(pair)) {
            ym |= 1L << Yaku.SHOUSUUSHII;
        }
        if (col.honors()) {
            ym |= 1L << Yaku.TSUUIISOU;
        }
        if (col.green()) {
            ym |= 1L << Yaku.RYUUIISOU;
        }
        if (col.terminals()) {
            ym |= 1L << Yaku.CHINROUTOU;
        }
        if (kans == 4) {
            ym |= 1L << Yaku.SUUKANTSU;
        }
        if (melds.isEmpty() && col.suits() == 1 && !col.hasHonor() && nineGates(sets, pair)) {
            ym |= 1L << Yaku.CHUUREN;
        }
        if (ym != 0) {
            return new Candidate(13, 0, Long.bitCount(ym), ym);
        }
        // ---- normal yaku
        int[] han = {0};
        long bits = situational(ctx, menzen, han);
        bits |= colorYaku(col, menzen, han);
        boolean yakuhaiPair =
                Tiles.dragon(pair) || pair == ctx.seatWind() || pair == ctx.roundWind();
        boolean allSeq = triplets == 0;
        boolean pinfu = menzen && allSeq && !yakuhaiPair && wait == 0;
        if (pinfu) {
            bits |= 1L << Yaku.PINFU;
            han[0]++;
        }
        for (Set3 s : sets) {
            if (!s.triplet()) {
                continue;
            }
            int t = s.tile();
            if (t == Tiles.WHITE) {
                bits |= 1L << Yaku.HAKU;
                han[0]++;
            } else if (t == Tiles.GREEN) {
                bits |= 1L << Yaku.HATSU;
                han[0]++;
            } else if (t == Tiles.RED) {
                bits |= 1L << Yaku.CHUN;
                han[0]++;
            }
            if (t == ctx.seatWind()) {
                bits |= 1L << Yaku.SEAT_WIND;
                han[0]++;
            }
            if (t == ctx.roundWind()) {
                bits |= 1L << Yaku.ROUND_WIND;
                han[0]++;
            }
        }
        if (menzen) {
            int pk = 0;
            for (int i = 0; i < sets.size(); i++) {
                for (int j = i + 1; j < sets.size(); j++) {
                    Set3 a = sets.get(i);
                    Set3 b = sets.get(j);
                    if (a.kind() == Set3.SEQ && b.kind() == Set3.SEQ && a.tile() == b.tile()) {
                        pk++;
                    }
                }
            }
            if (pk == 2 || pk == 6) {
                bits |= 1L << Yaku.RYANPEIKOU;
                han[0] += 3;
            } else if (pk == 1 || pk == 3) {
                bits |= 1L << Yaku.IIPEIKOU;
                han[0]++;
            }
        }
        boolean[] seqAt = new boolean[27];
        boolean[] tripAt = new boolean[27];
        int seqs = 0;
        for (Set3 s : sets) {
            if (s.kind() == Set3.SEQ) {
                seqAt[s.tile()] = true;
                seqs++;
            } else if (s.tile() < 27) {
                tripAt[s.tile()] = true;
            }
        }
        for (int suit = 0; suit < 3; suit++) {
            int b = suit * 9;
            if (seqAt[b] && seqAt[b + 3] && seqAt[b + 6]) {
                bits |= 1L << Yaku.ITTSU;
                han[0] += menzen ? 2 : 1;
                break;
            }
        }
        for (int n = 0; n < 9; n++) {
            if (seqAt[n] && seqAt[n + 9] && seqAt[n + 18]) {
                bits |= 1L << Yaku.SANSHOKU;
                han[0] += menzen ? 2 : 1;
                break;
            }
        }
        for (int n = 0; n < 9; n++) {
            if (tripAt[n] && tripAt[n + 9] && tripAt[n + 18]) {
                bits |= 1L << Yaku.SANSHOKU_DOUKOU;
                han[0] += 2;
                break;
            }
        }
        if (triplets == 4) {
            bits |= 1L << Yaku.TOITOI;
            han[0] += 2;
        }
        if (concealedTriplets == 3) {
            bits |= 1L << Yaku.SANANKOU;
            han[0] += 2;
        }
        if (kans == 3) {
            bits |= 1L << Yaku.SANKANTSU;
            han[0] += 2;
        }
        if (dragons == 2 && Tiles.dragon(pair)) {
            bits |= 1L << Yaku.SHOUSANGEN;
            han[0] += 2;
        }
        if (!col.orphans() && seqs > 0 && Tiles.orphan(pair)) {
            boolean every = true;
            for (Set3 s : sets) {
                if (!s.hasOrphan()) {
                    every = false;
                    break;
                }
            }
            if (every) {
                if (col.hasHonor()) {
                    bits |= 1L << Yaku.CHANTA;
                    han[0] += menzen ? 2 : 1;
                } else {
                    bits |= 1L << Yaku.JUNCHAN;
                    han[0] += menzen ? 3 : 2;
                }
            }
        }
        if (han[0] == 0) {
            return new Candidate(0, 0, 0, 0);
        }
        return new Candidate(han[0], fu(sets, pair, wait, menzen, pinfu, ctx), 0, bits);
    }

    private static int fu(
            List<Set3> sets, int pair, int wait, boolean menzen, boolean pinfu, WinContext ctx) {
        if (pinfu) {
            return ctx.tsumo() ? 20 : 30;
        }
        int fu = 20;
        if (menzen && !ctx.tsumo()) {
            fu += 10;
        }
        if (ctx.tsumo()) {
            fu += 2;
        }
        for (Set3 s : sets) {
            if (!s.triplet()) {
                continue;
            }
            int f = s.concealed() ? 4 : 2;
            if (Tiles.orphan(s.tile())) {
                f *= 2;
            }
            if (s.kind() == Set3.KAN) {
                f *= 4;
            }
            fu += f;
        }
        if (Tiles.dragon(pair)) {
            fu += 2;
        }
        if (pair == ctx.seatWind()) {
            fu += 2;
        }
        if (pair == ctx.roundWind()) {
            fu += 2;
        }
        if (wait == 1 || wait == 2) {
            fu += 2;
        }
        if (!menzen && fu == 20) {
            fu = 30;
        }
        return (fu + 9) / 10 * 10;
    }

    /** 1112345678999 + any of the suit (closed, no calls). */
    private static boolean nineGates(List<Set3> sets, int pair) {
        int[] c = new int[9];
        int base = pair / 9 * 9;
        c[pair - base] += 2;
        for (Set3 s : sets) {
            if (s.kind() == Set3.SEQ) {
                c[s.tile() - base]++;
                c[s.tile() - base + 1]++;
                c[s.tile() - base + 2]++;
            } else {
                c[s.tile() - base] += 3;
            }
        }
        if (c[0] < 3 || c[8] < 3) {
            return false;
        }
        for (int i = 1; i < 8; i++) {
            if (c[i] < 1) {
                return false;
            }
        }
        return true;
    }
}
