package wiki.creeper.harbor.fishing.session;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.fishing.content.FishingBalance;

class FirstFishingTest {
    @Test
    void holdsEveryBoundaryWithoutAdvancingTheCatch() {
        var b = new FishingBalance(Balance.of(Map.of()));
        var game =
                new Minigame(
                        b.minigame(Grade.COMMON),
                        new Minigame.Gear(0, 1, 1, 0, 12),
                        0.08,
                        new SplittableRandom(4));
        var guide = new FirstFishing();
        for (int i = 0; i < 300; i++) guide.practice(game, false);
        assertEquals(FirstFishing.Step.HOLD, guide.step());
        for (int i = 0; i < 300; i++) guide.practice(game, true);
        assertEquals(FirstFishing.Step.RELEASE, guide.step());
        assertTrue(game.inSafeZone());
        double high = game.tension();
        for (int i = 0; i < 300; i++) guide.practice(game, false);
        assertEquals(FirstFishing.Step.AGAIN, guide.step());
        assertTrue(game.tension() < high && game.inSafeZone());
        for (int i = 0; i < 60; i++) guide.practice(game, true);
        assertEquals(FirstFishing.Step.PLAY, guide.step());
        assertEquals(0, game.ticks());
        assertEquals(1.0, game.hpRatio(), 1e-6);
        assertTrue(game.inSafeZone());
        game.tick(new Minigame.Input(true, false, false));
        assertEquals(1, game.ticks());
    }
}
