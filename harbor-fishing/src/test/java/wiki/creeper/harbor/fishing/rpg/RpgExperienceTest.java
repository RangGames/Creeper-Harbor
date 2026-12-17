package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.fishing.data.FishingData;

class RpgExperienceTest {
    private final RpgExperience fight = new RpgExperience();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final Balance settings = Balance.of(Map.of());

    @Test
    void dropRollUsesTotalDamageInsteadOfLastHit() {
        fight.record(a, 4);
        fight.record(b, 2);
        fight.record(a, 4);
        fight.record(b, 2);
        assertEquals(a, fight.dropWinner(settings, 29));
        assertNull(fight.dropWinner(settings, 30));
        assertNull(fight.dropWinner(Balance.of(Map.of("rpg.crab_drop_percent", "0")), 0));
        fight.reset();
        assertNull(fight.dropWinner(settings, 0));
        fight.record(b, 5);
        fight.record(a, 5);
        assertEquals(b, fight.dropWinner(settings, 0));
    }

    @Test
    void fractionalGoldSurvivesOtherRewardsAndAddsUp() {
        fight.record(a, 8);
        fight.record(b, 2);
        assertEquals(0, fight.share(settings, a, 10, 17, false, 0).whole());
        int carryA = 0;
        int carryB = 0;
        long totalA = 0;
        long totalB = 0;
        for (int i = 0; i < 10; i++) {
            var first = fight.goldShare(settings, a, 10, carryA);
            var second = fight.goldShare(settings, b, 10, carryB);
            totalA += first.whole();
            totalB += second.whole();
            carryA =
                    FishingData.EMPTY
                            .withGoldRemainder(first.remainder())
                            .withCrabReward(123)
                            .withMissedBig(2)
                            .withFood(null)
                            .rpgGoldRemainder();
            carryB = second.remainder();
        }
        assertEquals(12, totalA);
        assertEquals(3, totalB);
        assertEquals(0, carryA + carryB);
    }

    @Test
    void soloAndFirst() {
        fight.record(a, 10);
        assertEquals(5, fight.share(settings, a, 10, 1, true, 0).whole());
        assertEquals(1, fight.share(settings, a, 10, 1, false, 0).whole());
        assertEquals(0, fight.share(settings, a, 10, 17, true, 0).whole());
    }

    @Test
    void boundaries() {
        int[] expected = {100, 100, 70, 70, 30, 30, 0};
        int[] gaps = {-1, 5, 6, 10, 11, 15, 16};
        for (int i = 0; i < gaps.length; i++)
            assertEquals(expected[i], RpgExperience.percent(settings, gaps[i]));
    }

    @Test
    void sharingAndReset() {
        fight.record(a, 4);
        fight.record(a, 2);
        fight.record(b, 4);
        assertEquals(3, fight.share(settings, a, 10, 1, true, 0).whole());
        assertEquals(2, fight.share(settings, b, 10, 1, true, 0).whole());
        assertEquals(600000, fight.share(settings, a, 10, 1, false, 0).remainder());
        fight.reset();
        fight.record(b, 10);
        assertEquals(0, fight.share(settings, a, 10, 1, true, 0).whole());
        assertEquals(1, fight.share(settings, b, 10, 1, false, 0).whole());
    }

    @Test
    void partialSharesSurviveOtherFishingUpdates() {
        fight.record(a, 5);
        int carry = 0;
        long total = 0;
        for (int i = 0; i < 20; i++) {
            var share = fight.share(settings, a, 10, 12, false, carry);
            total += share.whole();
            var data =
                    FishingData.EMPTY
                            .withCrabReward(share.remainder())
                            .withMissedBig(1)
                            .withFood(null);
            assertTrue(data.crabDefeated());
            carry = data.rpgRemainder();
        }
        assertEquals(3, total);
        assertEquals(0, carry);
    }
}
