package wiki.creeper.harbor.social.fleet;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.social.fleet.FleetRules.*;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class FleetRulesTest {
    @Test
    void rgb() {
        assertEquals("39C5BB", color("#39c5bb"));
        assertEquals("39C5BB", color("57 197 187"));
        assertEquals("0033FF", color("0,51,255"));
        for (String bad : new String[] {"#abc", "1 2", "1 2 -3", "256 255 254", "red", "FFFFFF00"})
            assertEquals("", color(bad));
    }

    @Test
    void everyPixelRoundTrips() {
        String grid = "------".repeat(64);
        for (int i = 0; i < 64; i++) grid = paint(grid, i, color(i + " 255 " + (63 - i)));
        assertTrue(validBadge(grid));
        assertEquals(384, grid.length());
        for (int i = 0; i < 64; i++)
            assertEquals(color(i + " 255 " + (63 - i)), grid.substring(6 * i, 6 * i + 6));
        assertFalse(validBadge(grid.substring(6)));
        assertFalse(validBadge(grid + "------"));
        assertThrows(
                IllegalArgumentException.class, () -> paint("------".repeat(64), 64, "000000"));
        assertEquals("------", paint(grid, 63, "------").substring(378));
    }

    @Test
    void rolesAndNames() {
        assertTrue(canManage(4, 3));
        assertTrue(canManage(3, 2));
        assertFalse(canManage(2, 1));
        assertFalse(canManage(3, 3));
        assertFalse(canManage(3, 4));
        assertTrue(validName("푸른바다_1"));
        assertFalse(validName("x"));
        assertFalse(validName("a/b"));
    }

    @Test
    void mondayAndGrowth() {
        int monday = Math.toIntExact(LocalDate.of(2026, 12, 14).toEpochDay());
        assertEquals(monday, week(monday + 6));
        assertEquals(monday + 7, week(monday + 7));
        assertEquals(1, level(249, 250));
        assertEquals(2, level(250, 250));
        assertEquals(3, level(750, 250));
        assertEquals(10, level(Long.MAX_VALUE, 250));
        for (int n = 1; n < 10; n++)
            assertTrue(size(n) < size(n + 1) && LIMITS.get(n - 1) < LIMITS.get(n));
    }
}
