package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MorayRiseTest {
    @Test
    void clearsTheWreckRailWithoutChangingTheSwimLevel() {
        MorayRise rise = new MorayRise();
        assertFalse(rise.advance(0, false));
        for (long tick = 1; tick <= 24; tick++) {
            double previous = rise.offset();
            assertEquals(tick % 2 == 0, rise.advance(tick, true));
            assertTrue(rise.offset() - previous < .45 * 2.1 / 2);
        }
        assertFalse(rise.advance(26, true));
        // Deck center eye line to the head, sampled at the near edge of the central rail.
        double railY = 31.52 + (28.0 + rise.offset() - 31.52) * (8.5 / 13.5);
        assertTrue(railY > 32.5);
        for (long tick = 27; tick <= 50; tick++) rise.advance(tick, false);
        assertEquals(0, rise.offset());
        assertFalse(rise.advance(52, false));
    }

    @Test
    void diveResetsTheLiftAndWaitsForTheSurfacingMotion() {
        MorayRise rise = new MorayRise();
        for (long tick = 2; tick <= 24; tick += 2) rise.advance(tick, true);
        rise.reset(34);
        assertEquals(0, rise.offset());
        for (long tick = 25; tick < 34; tick++) assertFalse(rise.advance(tick, true));
        assertTrue(rise.advance(34, true));
        assertEquals(.4375, rise.offset());
    }

    @Test
    void shortWindowAndReopeningMoveFromTheCurrentHeight() {
        MorayRise rise = new MorayRise();
        rise.advance(2, true);
        rise.advance(4, true);
        double before = rise.offset();
        rise.advance(6, false);
        assertTrue(rise.offset() > 0);
        rise.advance(8, true);
        assertEquals(before, rise.offset());
        rise.reset(9);
        assertEquals(0, rise.offset());
    }
}
