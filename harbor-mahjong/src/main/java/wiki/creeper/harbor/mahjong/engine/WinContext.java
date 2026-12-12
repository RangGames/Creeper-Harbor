package wiki.creeper.harbor.mahjong.engine;

import java.util.List;

/**
 * Everything about a win besides the tiles.
 *
 * @param tsumo self-drawn (otherwise ron)
 * @param seatWind 27..30
 * @param roundWind 27..30
 * @param riichi 0 none, 1 riichi, 2 double riichi
 * @param doraIndicators shown indicators
 * @param uraIndicators under-indicators (counted only with riichi)
 * @param renhou ron before the first own draw counts as yakuman
 * @param doubleYakuman some yakuman count twice (see {@link Rules#F_DOUBLE_YAKUMAN})
 * @param aka red fives in the winning hand (each one dora)
 */
public record WinContext(
        boolean tsumo,
        int seatWind,
        int roundWind,
        int riichi,
        boolean ippatsu,
        boolean haitei,
        boolean houtei,
        boolean rinshan,
        boolean chankan,
        boolean tenhou,
        boolean chiihou,
        List<Integer> doraIndicators,
        List<Integer> uraIndicators,
        boolean renhou,
        boolean doubleYakuman,
        int aka) {

    /** A plain win (tests). */
    public static WinContext plain(boolean tsumo) {
        return new WinContext(
                tsumo,
                Tiles.EAST + 1,
                Tiles.EAST,
                0,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                List.of(),
                List.of(),
                false,
                false,
                0);
    }
}
