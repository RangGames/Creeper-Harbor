package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CrabAreasTest {
    @Test
    void radiusIncludesHeightAndExactBoundary() {
        assertTrue(CrabAreas.inside(9, 0, -12));
        assertTrue(CrabAreas.inside(-15, 0, 0));
        assertFalse(CrabAreas.inside(9, 0.01, -12));
        assertFalse(CrabAreas.inside(11, 0, 11));
    }

    @Test
    void livingCrabAlwaysShowsRed() {
        assertEquals(43, CrabAreas.pixels(10, 10));
        assertEquals(22, CrabAreas.pixels(5, 10));
        assertEquals(1, CrabAreas.pixels(1, 100));
        assertEquals(0, CrabAreas.pixels(0, 100));
    }
}
