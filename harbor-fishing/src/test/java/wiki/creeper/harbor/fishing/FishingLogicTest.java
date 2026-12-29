package wiki.creeper.harbor.fishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.fishing.api.MinigameResult;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.roll.QualityRoller;
import wiki.creeper.harbor.fishing.session.Minigame;

class FishingLogicTest {

    private static final FishingBalance BALANCE = new FishingBalance(Balance.of(Map.of()));

    private static FishDef fish(Grade grade) {
        return new FishDef(
                FishId.parse("fish/test"),
                1,
                "테스트",
                List.of(),
                grade,
                RegionId.parse("region/harbor"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                null,
                20,
                40,
                10,
                100,
                false,
                "harbor:fish/test",
                1);
    }

    @Test
    void qualityIsCappedByJobTier() {
        SplittableRandom random = new SplittableRandom(1);
        int capped = 0;
        int aboveOldLimit = 0;
        int atOldLimit = 0;
        for (int i = 0; i < 10_000; i++) {
            QualityRoller.Rolled r =
                    QualityRoller.roll(fish(Grade.COMMON), 0, Quality.of(3), BALANCE, random);
            assertTrue(r.quality().stars() <= 3);
            assertTrue(r.sizeCm() >= 20 && r.sizeCm() <= 40);
            if (r.capped()) {
                capped++;
                if (r.sizeCm() > 38) aboveOldLimit++;
                if (r.sizeCm() == 38) atOldLimit++;
            }
        }
        assertTrue(aboveOldLimit > 10 && aboveOldLimit < 45);
        assertTrue(atOldLimit < 20);
        // ★4 or higher chance 10%
        assertTrue(capped > 800 && capped < 1200, "capped=" + capped);
    }

    @Test
    void rodProgressionAndTrophiesDoNotDependOnJobTier() {
        var fish = fish(Grade.COMMON);
        var low = new SplittableRandom(42);
        var high = new SplittableRandom(42);
        var basic = new SplittableRandom(42);
        double bonus = BALANCE.rodSizeLuck(10, 10);
        assertEquals(0, BALANCE.rodSizeLuck(3, 0));
        assertEquals(0.22, bonus, 1e-10);
        assertEquals(BALANCE.rodSizeLuck(5, 5), BALANCE.rodSizeLuck(5, 10));
        assertEquals(48, QualityRoller.recordLimit(fish));
        int trophies = 0;
        int plain = 0;
        int smallFive = 0;
        double gain = 0;
        for (int i = 0; i < 200000; i++) {
            var a =
                    QualityRoller.roll(
                            fish,
                            0,
                            Quality.of(3),
                            BALANCE,
                            low,
                            bonus,
                            BALANCE.trophyChance(bonus));
            var b =
                    QualityRoller.roll(
                            fish,
                            0,
                            Quality.of(5),
                            BALANCE,
                            high,
                            bonus,
                            BALANCE.trophyChance(bonus));
            var c =
                    QualityRoller.roll(
                            fish, 0, Quality.of(5), BALANCE, basic, 0, BALANCE.trophyChance(0));
            assertEquals(a.sizeCm(), b.sizeCm());
            assertEquals(b.quality(), c.quality());
            assertTrue(a.sizeCm() >= 20 && a.sizeCm() <= 48);
            gain += b.sizeCm() - c.sizeCm();
            if (b.sizeCm() > 40) trophies++;
            if (c.sizeCm() > 40) plain++;
            if (b.sizeCm() < 25 && b.quality().stars() == 5) smallFive++;
        }
        assertTrue(plain > 125 && plain < 275);
        assertTrue(trophies > 300 && trophies < 540);
        assertTrue(smallFive > 150);
        assertTrue(gain / 200000 > 0.45);
    }

    @Test
    void baseSizeDistributionUsesDisplayedTenths() {
        var random = new SplittableRandom(124);
        var species = fish(Grade.COMMON);
        int[] counts = new int[6];
        int samples = 500000;
        for (int i = 0; i < samples; i++) {
            double cm =
                    QualityRoller.roll(
                                    species,
                                    0,
                                    Quality.of(3),
                                    BALANCE,
                                    random,
                                    0,
                                    BALANCE.trophyChance(0))
                            .sizeCm();
            int band = cm > 40 ? 5 : Math.min(4, (int) ((cm - 20) / 4));
            counts[band]++;
        }
        double[] expected = {0.05, 0.2, 0.5, 0.2, 0.049, 0.001};
        for (int i = 0; i < counts.length; i++) {
            double p = expected[i];
            assertEquals(samples * p, counts[i], 5 * Math.sqrt(samples * p * (1 - p)));
        }
    }

    @Test
    void luckRaisesAverageSize() {
        SplittableRandom random = new SplittableRandom(2);
        double plain = 0;
        double lucky = 0;
        for (int i = 0; i < 20_000; i++) {
            plain +=
                    QualityRoller.roll(fish(Grade.COMMON), 0, Quality.of(5), BALANCE, random)
                            .sizeCm();
            lucky +=
                    QualityRoller.roll(fish(Grade.COMMON), 0.1, Quality.of(5), BALANCE, random)
                            .sizeCm();
        }
        assertTrue(lucky > plain);
    }

    private static MinigameResult play(
            Grade grade, java.util.function.Function<Minigame, Boolean> strategy) {
        Minigame game =
                new Minigame(
                        BALANCE.minigame(grade),
                        new Minigame.Gear(0, 1, 1, 0, 12),
                        0.08,
                        new SplittableRandom(3));
        for (int t = 0; t < 20 * 120; t++) {
            boolean reel = strategy.apply(game);
            MinigameResult result = game.tick(new Minigame.Input(reel, false, false));
            if (result != null) {
                return result;
            }
        }
        return MinigameResult.ABORTED;
    }

    @Test
    void keepingTensionInSafeZoneCatchesCommonFish() {
        MinigameResult result =
                play(Grade.COMMON, g -> g.tension() < (g.safeLow() + g.safeHigh()) / 2);
        assertEquals(MinigameResult.CAUGHT, result);
    }

    @Test
    void alwaysReelingBreaksTheLine() {
        assertEquals(MinigameResult.LINE_BROKE, play(Grade.RARE, g -> true));
    }

    @Test
    void neverReelingLetsTheFishEscape() {
        assertEquals(MinigameResult.ESCAPED, play(Grade.COMMON, g -> false));
    }
}
