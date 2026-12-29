package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class OxTimerTest {
    @Test
    void fadesToRedAndHoldsUntilTimeout() {
        assertEquals(new OxTimer(114, 0xc7e162, 0xa8cf56, 0x8ebc51), OxTimer.frame(140, 140));
        assertEquals(new OxTimer(74, 0xffcf6d, 0xf9a93c, 0xdf822c), OxTimer.frame(90, 140));
        int last = 114;
        for (int t = 140; t >= 0; t--) {
            var frame = OxTimer.frame(t, 140);
            assertTrue(last - frame.width() >= 0 && last - frame.width() <= 1);
            assertEquals(Math.ceilDiv(t * 114, 140), frame.width());
            assertEquals(t <= 40, frame.fill() == 0xf04446);
            if (t <= 40)
                assertEquals(new OxTimer(frame.width(), 0xff9180, 0xf04446, 0xb41f31), frame);
            last = frame.width();
        }
    }

    @Test
    void tickingAndSkippingResetTheBarWithoutExtraSecondEvents() {
        var game =
                new OxGame(
                        OxGame.parse(List.of("1\tA\tQ\t1\tE", "2\tB\tR\t1\tE", "3\tC\tS\t1\tE")));
        var full = game.timer();
        for (int i = 1; i <= 60; i++) {
            int before = game.timer().width();
            assertEquals(i % 20 == 0, game.tick());
            if (i < 60) assertTrue(before - game.timer().width() <= 2);
        }
        assertEquals(full, game.timer());
        assertTrue(game.choose(true));
        for (int i = 1; i <= 140; i++) {
            assertEquals(OxTimer.frame(141 - i, 140), game.timer());
            assertEquals(i % 20 == 0, game.tick());
        }
        assertEquals(OxGame.Phase.EXPLANATION, game.phase());
        assertEquals(full, game.timer());
        game.tick();
        assertTrue(game.advance());
        assertEquals(full, game.timer());
        game.tick();
        assertTrue(game.choose(true));
        assertTrue(game.advance());
        assertEquals(full, game.timer());
    }
}
