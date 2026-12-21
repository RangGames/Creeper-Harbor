package wiki.creeper.harbor.core.jump;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class JumpZoneTest {
    @Test
    void physics() {
        for (double height : new double[] {1, 2.5, 5, 12, 24})
            for (double distance : new double[] {0, 5, 12, 18}) {
                var v = new JumpZone(0, 0, 0, 90, height, distance).launch(false, 0);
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
        assertTrue(z.contains(-12, 64.5, 1, false));
        assertFalse(z.contains(-12, 65.5, 1, false));
        assertFalse(z.contains(-10, 64.5, 1, false));
        assertTrue(z.overlaps(new JumpZone(-11, 64.5, 1, 0, 1, 0)));
        assertFalse(z.overlaps(new JumpZone(-8, 64.5, 1, 0, 1, 0)));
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

    @Test
    void waterAndBoundary() {
        var pad = JumpZone.decode("0 64 0 0 5 12");
        assertTrue(pad.contains(2, 64, 0, false));
        assertFalse(pad.contains(2.01, 64, 0, true));
        assertFalse(pad.contains(1, 62.5, 0, false));
        assertTrue(pad.contains(1, 62.5, 0, true));
        assertFalse(pad.contains(1, 61.5, 0, true));
        assertFalse(pad.hasLeft(1.9, 62.5, 0, false, true));
        assertFalse(pad.hasLeft(0, 70, 0, false, false));
        assertTrue(pad.hasLeft(2.2, 64, 0, false, true));
        var next = new JumpZone(3, 64, 0, 0, 5, 12);
        assertEquals(next, JumpZone.nearest(java.util.List.of(pad, next), 1.9, 63, 0, true));
        assertTrue(pad.overlaps(next));
        assertFalse(pad.overlaps(new JumpZone(4, 64, 0, 0, 5, 12)));
    }

    @Test
    void waterLaunchClearsSurface() {
        for (double depth : new double[] {0, .4, 1.4, 2.2})
            for (double height : new double[] {1, 5, 24}) {
                var v = new JumpZone(0, 64, 0, 0, height, 18).launch(true, 64 - depth);
                assertTrue(v.y() > 0 && v.y() < 3.9 && v.z() > 0 && v.z() < 3.9);
                double rise = 0, dy = v.y();
                while (dy > 0) {
                    boolean wet = rise == 0 || rise < depth;
                    rise += dy;
                    dy = wet ? dy * .8 - .005 : (dy - .08) * .98;
                }
                assertTrue(rise >= depth + height - 1e-6);
            }
    }

    @Test
    void beamRespectsCeilings() {
        assertEquals(4, JumpEffects.clearance(64.09, 72), 1e-5);
        assertEquals(1.88, JumpEffects.clearance(64.09, 66), 1e-5);
        assertEquals(2.38, JumpEffects.clearance(64.59, 67), 1e-5);
    }

    @Test
    void rippleExpandsAndFadesWhileHalosOnlyRise() {
        for (boolean floor : new boolean[] {true, false}) {
            var prev = JumpEffects.frame(floor, 0);
            assertEquals(0, prev.opacity());
            assertEquals(12, JumpEffects.frame(floor, .12).opacity());
            for (int i = 1; i <= 100; i++) {
                var next = JumpEffects.frame(floor, i / 100.0);
                if (floor) {
                    assertEquals(0, next.y());
                    assertTrue(next.width() > prev.width());
                } else {
                    assertEquals(prev.width(), next.width());
                    assertTrue(next.y() > prev.y());
                }
                if (i > 12) assertTrue(next.opacity() <= prev.opacity());
                prev = next;
            }
            assertEquals(0, prev.opacity());
            assertEquals(floor ? JumpZone.RADIUS : 1, prev.width() * 60 / 128, 1e-5);
        }
    }
}
