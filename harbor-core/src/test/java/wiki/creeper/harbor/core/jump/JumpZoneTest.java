package wiki.creeper.harbor.core.jump;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class JumpZoneTest {
    @Test
    void physics() {
        for (double height : new double[] {1, 2.5, 5, 12, 24})
            for (double distance : new double[] {0, 5, 12, 18}) {
                var v = new JumpZone(0, 0, 0, 90, height, distance).launch();
                double dx = v.x(), dy = v.y(), y = 0, x = 0, peak = 0;
                assertEquals(0, v.z(), 1e-8);
                assertTrue(Math.abs(dx) < 3.9 && dy < 3.9);
                for (int i = 0; i < 160; i++) {
                    x += dx;
                    y += dy;
                    peak = Math.max(y, peak);
                    if (y <= 0) break;
                    dx *= i == 0 ? .546 : .91;
                    dy = (dy - .08) * .98;
                }
                assertEquals(height, peak, 1e-6);
                assertEquals(-distance, x, 1e-6);
            }
    }

    @Test
    void roundTrip() {
        var z = new JumpZone(-12.3, 64.5, 1.05, -35, 2.5, 8);
        assertEquals(z, JumpZone.decode(z.encode()));
        assertTrue(z.contains(-12, 64.5, 1));
        assertFalse(z.contains(-12, 65.5, 1));
        assertFalse(z.contains(-11, 64.5, 1));
        assertTrue(z.overlaps(new JumpZone(-11, 64.5, 1, 0, 1, 0)));
        assertFalse(z.overlaps(new JumpZone(-10, 64.5, 1, 0, 1, 0)));
    }

    @Test
    void bounds() {
        for (String row :
                new String[] {
                    "",
                    "0 0 0 0 0 0",
                    "0 0 0 0 1 -1",
                    "0 0 0 0 NaN 1",
                    "0 0 0 0 1 19",
                    "0 0 0 0 25 0"
                }) assertThrows(IllegalArgumentException.class, () -> JumpZone.decode(row));
    }
}
