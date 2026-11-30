package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossBalance;

/** Harpoon combo chain and ranks of the shader HUD. */
class ComboMeterTest {

    @Test
    void chainsWithinTheWindowAndRanksUp() {
        ComboMeter c = new ComboMeter(100, new int[] {1, 3, 5, 7, 9, 11});
        assertTrue(c.hit(0, 10));
        assertEquals(1, c.rank());
        assertFalse(c.hit(50, 10));
        assertTrue(c.hit(100, 10));
        assertEquals(3, c.count());
        assertEquals(2, c.rank());
        assertEquals(100, c.rankAt());
        // Too late: the chain restarts
        assertTrue(c.hit(201, 12));
        assertEquals(1, c.count());
        assertEquals(1, c.rank());
        assertEquals(2, c.bestRank());
        assertEquals(12, c.lastDamage());
    }

    @Test
    void expiresAfterTheHudFaded() {
        ComboMeter c = new ComboMeter(20, new int[] {1, 2, 3, 4, 5, 6});
        c.hit(0, 1);
        c.expire(40);
        assertEquals(1, c.count());
        c.expire(61);
        assertEquals(0, c.count());
        assertEquals(0, c.rank());
        assertEquals(1, c.bestRank());
    }

    @Test
    void balanceDefaults() {
        BossBalance bb = BossBalance.defaults();
        assertEquals(100, bb.hudComboTicks());
        int[] hits = bb.hudRankHits();
        assertEquals(6, hits.length);
        for (int i = 1; i < hits.length; i++) {
            assertTrue(hits[i] > hits[i - 1]);
        }
    }
}
