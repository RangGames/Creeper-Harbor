package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossDef;

/** Groggy window after a countered pattern. */
class GroggyTest {

    @Test
    void windowOpensAndEndsOnce() {
        Groggy g = new Groggy();
        assertFalse(g.active(0));
        assertTrue(g.start(100, 60, BossDef.CounterBy.CAPTAIN_DODGE));
        assertTrue(g.active(159));
        assertFalse(g.ended(159));
        assertFalse(g.active(160));
        assertTrue(g.ended(160));
        assertFalse(g.ended(161));
        assertEquals(BossDef.CounterBy.CAPTAIN_DODGE, g.cause());
    }

    @Test
    void secondCounterOnlyLengthens() {
        Groggy g = new Groggy();
        g.start(0, 100, BossDef.CounterBy.ANCHORS_HOLD);
        assertFalse(g.start(50, 20, BossDef.CounterBy.HARPOON_WEAK));
        assertEquals(100, g.until());
        assertFalse(g.start(90, 40, BossDef.CounterBy.HARPOON_WEAK));
        assertEquals(130, g.until());
        g.clear();
        assertFalse(g.active(91));
    }

    @Test
    void anchorsHoldNeedsTheShare() {
        assertTrue(Groggy.held(21, 30, 0.7));
        assertFalse(Groggy.held(20, 30, 0.7));
        assertFalse(Groggy.held(0, 30, 0));
        assertFalse(Groggy.held(5, 0, 0.5));
    }
}
