package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.CatfishHunt.Beat;

class CatfishHuntTest {
    @Test
    void volleyKeepsTheFirstCounterWindowOpen() {
        for (boolean angry : new boolean[] {true, false}) {
            int first = CatfishHunt.windup(26, angry);
            assertTrue(first >= 32);
            assertTrue(9 + CatfishHunt.windup(26, angry) > first);
            assertEquals(60, CatfishHunt.windup(60, angry));
        }
    }

    @Test
    void timing() {
        assertEquals(Beat.WAIT, CatfishHunt.beat(19, false));
        assertEquals(Beat.STRIKE, CatfishHunt.beat(18, false));
        assertEquals(Beat.WAIT, CatfishHunt.beat(15, true));
        assertEquals(Beat.STRIKE, CatfishHunt.beat(14, true));
        assertEquals(Beat.STRIKE, CatfishHunt.beat(7, true));
        assertEquals(Beat.PERFECT, CatfishHunt.beat(6, true));
        assertEquals(Beat.PERFECT, CatfishHunt.beat(1, false));
        assertEquals(Beat.CLOSED, CatfishHunt.beat(0, false));
        assertEquals(Beat.CLOSED, CatfishHunt.beat(-1, true));
    }

    @Test
    void staysInFrontOfRaft() {
        for (int i = 0; i < 400; i++) {
            for (boolean angry : new boolean[] {true, false}) {
                var p = CatfishHunt.swim(i, angry);
                assertTrue(Math.hypot(p.x(), p.depth()) < 16);
                assertTrue(p.depth() > 11);
            }
        }
    }

    @Test
    void mirroredLungeAndRope() {
        assertEquals(-CatfishHunt.rush(.5, 1).x(), CatfishHunt.rush(.5, -1).x());
        assertEquals(10.5, CatfishHunt.rush(1, 1).depth());
        assertEquals(15, CatfishHunt.tug(-1, 1, true, 0).depth());
        assertEquals(11, CatfishHunt.tug(1, -1, false, 0).depth());
        assertEquals(2.5, CatfishHunt.tug(0, 1, false, 0).x());
    }
}
