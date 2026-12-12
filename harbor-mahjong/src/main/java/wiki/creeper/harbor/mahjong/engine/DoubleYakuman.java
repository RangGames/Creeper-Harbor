package wiki.creeper.harbor.mahjong.engine;

/** Double yakuman forms (rule {@link Rules#F_DOUBLE_YAKUMAN}). */
final class DoubleYakuman {

    private DoubleYakuman() {}

    /**
     * Extra yakuman for the double forms: thirteen-wait kokushi, single-wait suuankou, pure nine
     * gates (nine waits), big four winds. {@code concealed} includes the winning tile.
     */
    static int extra(long bits, int[] concealed, int winTile) {
        int n = 0;
        if ((bits >> Yaku.KOKUSHI & 1) != 0 && concealed[winTile] == 2) {
            n++;
        }
        if ((bits >> Yaku.SUUANKOU & 1) != 0 && concealed[winTile] == 2) {
            n++;
        }
        if ((bits >> Yaku.DAISUUSHII & 1) != 0) {
            n++;
        }
        if ((bits >> Yaku.CHUUREN & 1) != 0 && !Tiles.honor(winTile)) {
            int base = winTile - winTile % 9;
            int[] pure = {3, 1, 1, 1, 1, 1, 1, 1, 3};
            boolean ok = true;
            for (int i = 0; i < 9; i++) {
                int c = concealed[base + i] - (base + i == winTile ? 1 : 0);
                if (c != pure[i]) {
                    ok = false;
                }
            }
            if (ok) {
                n++;
            }
        }
        return n;
    }
}
