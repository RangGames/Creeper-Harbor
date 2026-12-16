package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class RaftCellsTest {
    @Test
    void sameEntranceSupportsIndependentPartiesAndSlotReuse() {
        var active = new HashSet<Integer>();
        for (int i = 0; i < 6; i++) {
            int id = RaftCells.firstFree(6, active::contains);
            assertEquals(i, id);
            assertTrue(active.add(id));
        }
        assertEquals(-1, RaftCells.firstFree(6, active::contains));
        active.remove(2);
        assertEquals(2, RaftCells.firstFree(6, active::contains));
        assertEquals(-1, RaftCells.firstFree(0, active::contains));
    }

    @Test
    void evenMaxViewDistanceCannotReachANeighbouringCell() {
        for (int i = 0; i < 6; i++) {
            double x = RaftCells.x(i), z = RaftCells.z();
            assertTrue(RaftCells.contains(i, x - 22, z + 22));
            assertTrue(RaftCells.contains(i, x + 22, z - 22));
            assertFalse(RaftCells.contains(i, x + 33, z));
            assertFalse(RaftCells.contains(i, x, z - 33));
            for (int j = 0; j < 6; j++)
                if (i != j) {
                    assertFalse(RaftCells.contains(j, x, z));
                    assertTrue(Math.abs(x - RaftCells.x(j)) - 64 > 2 * 32 * 16);
                }
        }
    }
}
