package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LaunchSearchTest {
    @Test
    void prefersTheOpenSeaToRaisedPoolsAndIncludesHighDecks() {
        LaunchSearch.Clear berth =
                (x, y, z) -> (x == 2379 && y == 30 && z == 14) || (x == 2373 && y == 29 && z == 14);
        var sea = new LaunchSearch.Cell(2373, 29, 14);
        for (int deck = 28; deck <= 31; deck++) {
            assertEquals(sea, LaunchSearch.nearest(2377.5, deck, 14.5, 10, 29, berth));
        }
        assertNull(LaunchSearch.nearest(2377.5, 30, 14.5, 3, 29, berth));
        assertNull(LaunchSearch.nearest(2377.5, 35, 14.5, 10, 29, berth));
    }

    @Test
    void usesTheProvidedLevelAndHonorsTheSearchRadiusAcrossNegativeCoordinates() {
        LaunchSearch.Clear berth = (x, y, z) -> z == 1920 && x == -1917;
        var at = new LaunchSearch.Cell(-1917, 64, 1920);
        assertEquals(at, LaunchSearch.nearest(-1913.5, 64, 1920.5, 3, 64, berth));
        assertNull(LaunchSearch.nearest(-1913.5, 65, 1920.5, 3, 64, berth));
        assertNull(LaunchSearch.nearest(-1913.5, 64, 1920.5, 3, 64, (x, y, z) -> false));
    }

    @Test
    void keepsTheLocalWaterSearchAwayFromPiers() {
        LaunchSearch.Clear berth = (x, y, z) -> x == 8 && z == 8 && (y == 64 || y == 66);
        assertEquals(
                new LaunchSearch.Cell(8, 64, 8),
                LaunchSearch.nearest(8.5, 65, 8.5, 10, null, berth));
        assertEquals(
                new LaunchSearch.Cell(8, 66, 8),
                LaunchSearch.nearest(8.5, 66, 8.5, 10, null, berth));
        assertNull(LaunchSearch.nearest(8.5, 68, 8.5, 10, null, berth));
    }
}
