package wiki.creeper.harbor.mahjong.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class ScorerTest {

    /**
     * closed (with the winning tile) | melds | winning tile | options | expected "han/fu", "ymN" or
     * "none". Seat wind south and round wind east unless "seat=E" etc.
     */
    static Stream<Arguments> hands() {
        String[] rows = {
            // pinfu tanyao family
            "234m567m234p678s55s | - | 6s | - | 2/30",
            "234m567m234p678s55s | - | 6s | tsumo | 3/20",
            "234m567m234p678s55s | - | 6s | riichi | 3/30",
            "234m567m234p678s55s | - | 6s | riichi ippatsu tsumo | 5/20",
            "234m567m234p678s55s | - | 6s | double | 4/30",
            "234m567m234p678s55s | - | 6s | tsumo haitei | 4/20",
            "234m567m234p678s55s | - | 6s | houtei | 3/30",
            "234m567m234p678s55s | - | 6s | dora=1m | 3/30",
            "234m567m234p678s55s | - | 6s | riichi dora=4p ura=1m | 4/30",
            "234m567m234p678s55s | - | 6s | dora=4s | 4/30",
            "234m567m234p678s55s | - | 6s | chankan | 3/30",
            "234m567m234p678s55s | - | 6s | seat=E tsumo | 3/20",
            "234m567m234p678s55s | - | 6s | tsumo tenhou | ym1",
            "234m567m234p678s55s | - | 6s | tsumo chiihou | ym1",
            // waits
            "234m567m234p55s678s | - | 7s | - | 1/40",
            "234m567m234p55s678s | - | 7s | tsumo | 2/30",
            "123m567m234p55s678s | - | 3m | - | none",
            "123m567m234p55s678s | - | 3m | riichi | 1/40",
            "234m567m234p678s55s | - | 5s | - | 1/40",
            "234m567m678s555p88p | - | 5p | - | 1/40",
            "234m567m678s555p88p | - | 5p | tsumo | 2/30",
            // value honors and open hands
            "234m567m234p88s555z | - | 8s | - | 1/40",
            "234m567m234p88s | pon:777z | 8s | - | 1/30",
            "567m234p678s55s | chi:234m | 6s | - | 1/30",
            "234m567m234p88s111z | - | 8s | seat=E | 2/40",
            "234m567m234p678s11z | - | 6s | seat=E riichi | 1/40",
            "456p789s234s55p | chi:123m | 5p | - | none",
            "456p789s234s55p | chi:123m | 5p | houtei | 1/30",
            "456p789s234s55p | chi:123m | 5p | tsumo haitei | 1/30",
            // seven pairs
            "1133m5577p2288s66z | - | 6z | - | 2/25",
            "2233m5577p2288s44s | - | 4s | riichi tsumo | 5/25",
            "11225588m112277z | - | 7z | - | 5/25",
            "1199m1199p112233z | - | 3z | - | 4/25",
            "11223344556677z | - | 7z | - | ym1",
            // triplet hands
            "111m333p555s777z22s | - | 5s | tsumo | ym1",
            "111m333p555s777z22s | - | 5s | - | 5/60",
            "111m333p555s234s99m | - | 3s | tsumo | 3/40",
            "888s999m77s | pon:222m pon:555p | 7s | - | 2/40",
            "333p444s555z66s | pon:222m | 6s | - | 5/40",
            "222p222s567m88p | pon:222m | 8p | - | 3/40",
            "567m88p | kan:2222m kan:3333p ankan:4444s | 8p | - | 3/60",
            "999s777z22z | pon:111m pon:999p | 2z | - | 5/50",
            "234m567m234p55s | ankan:1111s | 5s | tsumo rinshan | 2/60",
            // dragons
            "555z666z777z123m99p | - | 9p | - | ym1",
            "555z666z77z123m456p | - | 4p | - | 4/50",
            // straights and colors
            "123456789m111z99m | - | 9m | - | 6/40",
            "123m234m567m789m55m | - | 9m | - | 7/30",
            "123m234m567m789m55m | - | 9m | tsumo riichi dora=4m dora=1m dora=8m | 15/20",
            "456p789p234s55m | chi:123p | 5m | - | 1/30",
            "123m456m789m123p55s | - | 5s | - | 2/40",
            "123m456m789m123p55s | - | 3p | - | 2/40",
            "123m456m789m234p55s | - | 4p | - | 3/30",
            "123m456m789m234p55s | - | 4p | riichi tsumo | 5/20",
            "123p456p789p99p | pon:111z | 9p | - | 4/30",
            "456789s222s55s | chi:123s | 5s | - | 6/30",
            // triple runs and pure/mixed outside
            "234m234p234s678m99s | - | 9s | - | 2/40",
            "234p234s567s88p | chi:234m | 8p | - | 2/30",
            "345m345p345s678p22z | - | 2z | - | 2/40",
            "223344m567p234s99p | - | 5p | - | 2/30",
            "223344m556677p99s | - | 9s | - | 3/40",
            "123m789p789s111z99s | - | 9s | - | 3/40",
            "123m789p789s111s99m | - | 9m | - | 3/40",
            // yakuman
            "19m19p19s1234567z1m | - | 1m | - | ym1",
            "19m19p19s1234567z9s | - | 9s | - | ym1",
            "111z222z333z555z77z | - | 7z | - | ym2",
            "234s234s666s888s66z | - | 8s | - | ym1",
            "999p11s | pon:111m pon:999m pon:111p | 1s | - | ym1",
            "111z222z333z444z55m | - | 5m | - | ym2",
            "111z222z333z44z123m | - | 3m | - | ym1",
            "11123455678999m | - | 5m | - | ym1",
            // double yakuman forms, renhou, red fives
            "19m19p19s1234567z1m | - | 1m | x2 | ym2",
            "19m19p19s1234567z1m | - | 9m | x2 | ym1",
            "11123455678999m | - | 5m | x2 | ym2",
            "11123455678999m | - | 1m | x2 | ym1",
            "111m333p555s777z22s | - | 2s | tsumo x2 | ym2",
            "111z222z333z444z55m | - | 5m | x2 | ym4",
            "234m567m234p678s55s | - | 6s | renhou | ym1",
            "234m567m234p678s55s | - | 6s | aka=1 | 3/30",
            "234m567m234p678s55s | - | 6s | aka=3 | 5/30",
            "55z | ankan:1111m kan:2222p kan:3333s kan:4444z | 5z | - | ym1",
        };
        List<Arguments> out = new ArrayList<>();
        for (String r : rows) {
            out.add(Arguments.of(r));
        }
        return out.stream();
    }

    @ParameterizedTest
    @MethodSource("hands")
    void scores(String row) {
        String[] p = row.split("\\|", -1);
        String closed = p[0].trim();
        List<Meld> melds = new ArrayList<>();
        if (!p[1].trim().equals("-")) {
            for (String m : p[1].trim().split(" ", -1)) {
                melds.add(Hands.meld(m));
            }
        }
        int win = Hands.tile(p[2].trim());
        WinContext ctx = context(p[3].trim());
        String expect = p[4].trim();
        ScoreResult r = Scorer.score(Hands.counts(closed), melds, win, ctx);
        if (expect.equals("none")) {
            assertNull(r, row);
            return;
        }
        assertNotNull(r, row);
        if (expect.startsWith("ym")) {
            assertEquals(Integer.parseInt(expect.substring(2)), r.yakuman(), row);
            assertEquals(8000 * r.yakuman(), r.basePoints(), row);
            return;
        }
        String[] hf = expect.split("/", -1);
        assertEquals(0, r.yakuman(), row);
        assertEquals(Integer.parseInt(hf[0]), r.han(), row + " han");
        assertEquals(Integer.parseInt(hf[1]), r.fu(), row + " fu");
        assertEquals(ScoreResult.basePoints(r.han(), r.fu(), 0), r.basePoints(), row);
    }

    private static WinContext context(String opts) {
        boolean tsumo = false;
        int riichi = 0;
        boolean ippatsu = false;
        boolean haitei = false;
        boolean houtei = false;
        boolean rinshan = false;
        boolean chankan = false;
        boolean tenhou = false;
        boolean chiihou = false;
        boolean renhou = false;
        boolean twice = false;
        int aka = 0;
        int seat = Tiles.EAST + 1;
        List<Integer> dora = new ArrayList<>();
        List<Integer> ura = new ArrayList<>();
        for (String o : opts.split(" ", -1)) {
            switch (o) {
                case "-", "" -> {}
                case "tsumo" -> tsumo = true;
                case "riichi" -> riichi = 1;
                case "double" -> riichi = 2;
                case "ippatsu" -> ippatsu = true;
                case "haitei" -> haitei = true;
                case "houtei" -> houtei = true;
                case "rinshan" -> rinshan = true;
                case "chankan" -> chankan = true;
                case "tenhou" -> tenhou = true;
                case "chiihou" -> chiihou = true;
                case "renhou" -> renhou = true;
                case "x2" -> twice = true;
                default -> {
                    if (o.startsWith("seat=")) {
                        seat = Tiles.EAST + "ESWN".indexOf(o.charAt(5));
                    } else if (o.startsWith("aka=")) {
                        aka = Integer.parseInt(o.substring(4));
                    } else if (o.startsWith("dora=")) {
                        dora.add(Hands.tile(o.substring(5)));
                    } else if (o.startsWith("ura=")) {
                        ura.add(Hands.tile(o.substring(4)));
                    } else {
                        throw new IllegalArgumentException(o);
                    }
                }
            }
        }
        return new WinContext(
                tsumo,
                seat,
                Tiles.EAST,
                riichi,
                ippatsu,
                haitei,
                houtei,
                rinshan,
                chankan,
                tenhou,
                chiihou,
                dora,
                ura,
                renhou,
                twice,
                aka);
    }

    @ParameterizedTest
    @CsvSource({
        "1, 30, 240",
        "1, 40, 320",
        "1, 110, 880",
        "2, 20, 320",
        "2, 25, 400",
        "2, 30, 480",
        "3, 30, 960",
        "3, 60, 1920",
        "3, 70, 2000",
        "4, 25, 1600",
        "4, 30, 1920",
        "4, 40, 2000",
        "5, 30, 2000",
        "6, 30, 3000",
        "7, 30, 3000",
        "8, 30, 4000",
        "10, 30, 4000",
        "11, 30, 6000",
        "12, 30, 6000",
        "13, 30, 8000",
        "20, 30, 8000"
    })
    void basePoints(int han, int fu, int base) {
        assertEquals(base, ScoreResult.basePoints(han, fu, 0));
    }

    @ParameterizedTest
    @CsvSource({
        // base, multiplier, paid
        "960, 4, 3900", "960, 6, 5800", "240, 2, 500", "240, 1, 300", "320, 4, 1300",
        "1920, 4, 7700", "1920, 6, 11600", "2000, 4, 8000", "2000, 6, 12000", "400, 1, 400"
    })
    void payments(int base, int mult, int paid) {
        assertEquals(paid, ScoreResult.ceil100(base * mult));
    }

    @Test
    void pinfuTanyaoBits() {
        ScoreResult r =
                Scorer.score(
                        Hands.counts("234m567m234p678s55s"),
                        List.of(),
                        Hands.tile("6s"),
                        WinContext.plain(false));
        assertNotNull(r);
        assertTrue(Yaku.has(r.yakuBits(), Yaku.PINFU));
        assertTrue(Yaku.has(r.yakuBits(), Yaku.TANYAO));
        assertEquals(2, Long.bitCount(r.yakuBits()));
    }

    @Test
    void ryanpeikouBeatsSevenPairs() {
        ScoreResult r =
                Scorer.score(
                        Hands.counts("223344m556677p99s"),
                        List.of(),
                        Hands.tile("9s"),
                        WinContext.plain(false));
        assertNotNull(r);
        assertTrue(Yaku.has(r.yakuBits(), Yaku.RYANPEIKOU));
    }

    @Test
    void incompleteHandIsNull() {
        assertNull(
                Scorer.score(
                        Hands.counts("234m567m234p678s59s"),
                        List.of(),
                        Hands.tile("9s"),
                        WinContext.plain(false)));
    }
}
