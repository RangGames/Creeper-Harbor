package wiki.creeper.harbor.mahjong.engine;

/**
 * Yaku numbers. They are the shader's label order (label 42 + number) and the bit positions of the
 * result bytes, so they must not be renumbered.
 */
public final class Yaku {

    public static final int RIICHI = 0;
    public static final int DOUBLE_RIICHI = 1;
    public static final int IPPATSU = 2;
    public static final int MENZEN_TSUMO = 3;
    public static final int TANYAO = 4;
    public static final int PINFU = 5;
    public static final int IIPEIKOU = 6;
    public static final int HAITEI = 7;
    public static final int HOUTEI = 8;
    public static final int RINSHAN = 9;
    public static final int CHANKAN = 10;
    public static final int HAKU = 11;
    public static final int HATSU = 12;
    public static final int CHUN = 13;
    public static final int SEAT_WIND = 14;
    public static final int ROUND_WIND = 15;
    public static final int CHIITOITSU = 16;
    public static final int CHANTA = 17;
    public static final int ITTSU = 18;
    public static final int SANSHOKU = 19;
    public static final int SANSHOKU_DOUKOU = 20;
    public static final int TOITOI = 21;
    public static final int SANANKOU = 22;
    public static final int SANKANTSU = 23;
    public static final int HONROUTOU = 24;
    public static final int SHOUSANGEN = 25;
    public static final int RYANPEIKOU = 26;
    public static final int JUNCHAN = 27;
    public static final int HONITSU = 28;
    public static final int CHINITSU = 29;
    // yakuman
    public static final int KOKUSHI = 30;
    public static final int SUUANKOU = 31;
    public static final int DAISANGEN = 32;
    public static final int TSUUIISOU = 33;
    public static final int RYUUIISOU = 34;
    public static final int CHINROUTOU = 35;
    public static final int SHOUSUUSHII = 36;
    public static final int DAISUUSHII = 37;
    public static final int CHUUREN = 38;
    public static final int SUUKANTSU = 39;
    public static final int TENHOU = 40;
    public static final int CHIIHOU = 41;
    public static final int RENHOU = 42;

    public static final int COUNT = 43;

    private Yaku() {}

    public static boolean has(long bits, int yaku) {
        return (bits >>> yaku & 1L) != 0;
    }
}
