package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IceChannelTest {
    private record Cell(int x, int z) {}

    private static Set<Cell> channel(double x, double z, double dx, double dz) {
        Set<Cell> open = new HashSet<>();
        IceChannel.ahead(x, z, dx, dz, (bx, bz) -> assertTrue(open.add(new Cell(bx, bz))));
        return open;
    }

    @Test
    void opensTheTwoForwardRowsWhenAligned() {
        assertEquals(
                Set.of(
                        new Cell(-1, -2100),
                        new Cell(0, -2100),
                        new Cell(1, -2100),
                        new Cell(-1, -2099),
                        new Cell(0, -2099),
                        new Cell(1, -2099)),
                channel(0.5, -2100.5, 0, 1));
        assertEquals(
                Set.of(
                        new Cell(-2, -5),
                        new Cell(-2, -4),
                        new Cell(-2, -3),
                        new Cell(-3, -5),
                        new Cell(-3, -4),
                        new Cell(-3, -3)),
                channel(-0.5, -3.5, -1, Math.cos(Math.PI / 2)));
    }

    @Test
    void coversBothCornersOfTheHullOnEveryHeading() {
        for (int angle = 0; angle < 360; angle++) {
            double dx = Math.cos(Math.toRadians(angle));
            double dz = Math.sin(Math.toRadians(angle));
            for (int i = 0; i < 12; i++) {
                double x = -87 + i / 12.0;
                double z = -2087 + ((i * 7) % 12) / 12.0;
                var open = channel(x, z, dx, dz);
                // Compare to an independent walk of the physical collision box.
                for (int step = 1; step <= 28; step++) {
                    double tx = x + dx * step / 16.0;
                    double tz = z + dz * step / 16.0;
                    checkHull(x, z, tx, tz, open);
                    // Movement is resolved one axis at a time. Check both axis orders.
                    double previous = Math.max(0, step - 10) / 16.0;
                    checkHull(x, z, x + dx * previous, tz, open);
                    checkHull(x, z, tx, z + dz * previous, open);
                }
            }
        }
    }

    private static void checkHull(double x, double z, double tx, double tz, Set<Cell> open) {
        final double half = 1.375 / 2;
        for (int bx = (int) Math.floor(tx - half); bx < tx + half; bx++) {
            for (int bz = (int) Math.floor(tz - half); bz < tz + half; bz++) {
                if (bx + 1 > x - half && bx < x + half && bz + 1 > z - half && bz < z + half)
                    continue;
                assertTrue(open.contains(new Cell(bx, bz)));
            }
        }
    }
}
