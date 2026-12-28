package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PlotBorderTest {
    @Test
    void borderFollowsInclusivePlotEdgesAcrossExpansions() {
        for (int grid : new int[] {-12, 0, 9}) {
            for (int size : new int[] {32, 33, 64, 96, 128}) {
                var b = PlotGrid.bounds(new PlotGrid.Cell(grid, -grid), 256, size);
                assertEquals(size, b.sideLength());
                double half = b.sideLength() / 2.0;
                assertEquals(b.minX(), b.centerX() - half);
                assertEquals(b.minZ(), b.centerZ() - half);
                assertEquals(b.maxX() + 1, b.centerX() + half);
                assertEquals(b.maxZ() + 1, b.centerZ() + half);
                assertTrue(b.contains(b.maxX() + 0.5, b.maxZ() + 0.5));
                assertFalse(b.contains(b.centerX() + half, b.centerZ()));
            }
        }
    }
}
