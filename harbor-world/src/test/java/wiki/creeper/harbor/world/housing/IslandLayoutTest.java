package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class IslandLayoutTest {
    @Test
    void landingsMatchMigratedGrid() {
        for (int id = 0; id < 10000; id++) {
            var cell = PlotGrid.cell(id);
            var b = PlotGrid.bounds(cell, 512, 32);
            int x = cell.x() * 512 + 256, z = cell.z() * 512 + 268;
            assertTrue(b.contains(x + 0.5, z + 0.5));
            assertTrue(IslandLayout.pier(IslandLayout.local(x, 512), IslandLayout.local(z, 512)));
            assertEquals(cell, PlotGrid.cellAt(x, z, 512));
        }
    }

    @Test
    void terrainHasSeabedAndDryCentre() {
        for (int x = -256; x < 256; x++)
            for (int z = -256; z < 256; z++) {
                int h = IslandLayout.height(x, z, x, z);
                assertTrue(h <= 0 && h >= -15);
                if (Math.abs(x) > 24 || Math.abs(z) > 24) assertEquals(-15, h);
                if (Math.abs(x) <= 2 && Math.abs(z) <= 4) assertEquals(0, h);
            }
    }

    @Test
    void expansionKeepsTheOriginalCentre() {
        int size = 32;
        for (int next : new int[] {48, 64, 80, 100, 128}) {
            assertEquals(next, IslandLayout.next(size, 128));
            var bounds = PlotGrid.bounds(new PlotGrid.Cell(-1, 0), 512, next);
            assertEquals(-256.0, bounds.centerX());
            assertEquals(256.0, bounds.centerZ());
            size = next;
        }
        assertEquals(-1, IslandLayout.next(size, 128));
    }
}
