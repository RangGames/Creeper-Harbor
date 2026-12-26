package wiki.creeper.harbor.boss.instance;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.instance.RaidLayout.Cell;

class RaidLayoutTest {
    private final Map<Cell, String> blocks = RaidLayout.blocks();

    @Test
    void tenDistinctBoardingPlacesOnSolidDeckWithHeadroom() {
        var used = new HashSet<Cell>();
        for (int i = 0; i < 10; i++) {
            Cell p = RaidLayout.berth(i);
            assertTrue(used.add(p));
            for (int x = p.x() - 1; x <= p.x() + 1; x++)
                for (int z = p.z() - 1; z <= p.z() + 1; z++) {
                    assertNotNull(blocks.get(new Cell(x, p.y() - 1, z)));
                    for (int y = p.y(); y <= p.y() + 2; y++)
                        assertFalse(blocks.containsKey(new Cell(x, y, z)));
                }
        }
    }

    @Test
    void architectureClearsTheEntireCombatZoneAndAdjacentParties() {
        assertFalse(blocks.isEmpty());
        for (Cell p : blocks.keySet()) {
            assertTrue(Math.hypot(p.x(), p.z()) > 34);
            assertTrue(Math.abs(p.x()) < 64 && Math.abs(p.z()) < 64);
        }
    }

    @Test
    void pierHasGuardRailsAndLitLandmarksAreStable() {
        for (int x = -7; x <= 7; x++)
            for (int z : new int[] {35, 46}) {
                assertNotNull(blocks.get(new Cell(x, 1, z)));
                assertEquals("CYAN_STAINED_GLASS", blocks.get(new Cell(x, 2, z)));
            }
        for (int x : new int[] {-19, 19})
            assertEquals("SEA_LANTERN", blocks.get(new Cell(x, 31, -44)));
        assertEquals("SEA_LANTERN", blocks.get(new Cell(0, 31, -45)));
        assertEquals(blocks, RaidLayout.blocks());
    }
}
