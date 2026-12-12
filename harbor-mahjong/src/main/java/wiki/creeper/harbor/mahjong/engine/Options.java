package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.List;

/** What a seat may do right now (the server re-checks every click against these). */
public final class Options {

    /** On the own turn. */
    @SuppressWarnings("ArrayRecordComponent") // internal snapshot, never mutated
    public record Turn(boolean tsumo, boolean riichi, List<Integer> kans, boolean[] allowed) {
        public static final Turn NONE = new Turn(false, false, List.of(), new boolean[Tiles.KINDS]);
    }

    /** After someone else's discard (or added kan). */
    public record React(boolean ron, boolean pon, boolean kan, List<Integer> chi) {
        public static final React NONE = new React(false, false, false, List.of());

        public boolean any() {
            return ron || pon || kan || !chi.isEmpty();
        }
    }

    private Options() {}

    /** Chi starts possible on {@code tile} with this hand. */
    static List<Integer> chiStarts(int[] hand, int tile) {
        List<Integer> out = new ArrayList<>(3);
        if (tile >= 27) {
            return out;
        }
        int n = tile % 9;
        for (int start = tile - 2; start <= tile; start++) {
            int sn = n - (tile - start);
            if (sn < 0 || sn > 6) {
                continue;
            }
            boolean ok = true;
            for (int t = start; t < start + 3; t++) {
                if (t != tile && hand[t] < 1) {
                    ok = false;
                }
            }
            if (ok) {
                out.add(start);
            }
        }
        return out;
    }

    /** Kuikae kinds for a chi of {@code start} taking {@code tile}: the tile and its swap. */
    static int[] chiKuikae(int start, int tile) {
        int swap = -1;
        if (tile == start && start % 9 <= 5) {
            swap = start + 3;
        } else if (tile == start + 2 && start % 9 >= 1) {
            swap = start - 1;
        }
        return new int[] {tile, swap};
    }
}
