package wiki.creeper.harbor.world.treasure;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TreasurePointTest {
    @Test
    void heightMismatchIsNotZero() {
        assertEquals(11, TreasurePoint.distance(true, 11, 0, 0));
        assertEquals("아래로 11블록", TreasurePoint.hint(121, 3, -11));
        assertFalse(TreasurePoint.inReach(121, 3));
    }

    @Test
    void sameReachForHintAndClaim() {
        assertTrue(TreasurePoint.inReach(18, 3));
        assertTrue(TreasurePoint.hint(18, 3, 3).contains("우클릭"));
        assertFalse(TreasurePoint.inReach(18.01, 3));
        assertTrue(TreasurePoint.hint(18.01, 3, 4).contains("위로"));
    }

    @Test
    void inaccessibleSitesUseSeabed() {
        assertEquals(17, TreasurePoint.height(45, 17, 29));
        assertEquals(17, TreasurePoint.height(-20, 17, 29));
        assertEquals(23, TreasurePoint.height(23, 17, 29));
        assertEquals(1, TreasurePoint.distance(false, 80, 0, 0));
    }
}
