package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DockWaitingTest {
    @Test
    void shellEnclosesEverySightLineInsideOneChunk() {
        int total = 0;
        for (int x = -7; x <= 7; x++)
            for (int y = -7; y <= 7; y++)
                for (int z = -7; z <= 7; z++) {
                    boolean edge = Math.abs(x) == 7 || Math.abs(y) == 7 || Math.abs(z) == 7;
                    assertEquals(edge, DockSafety.shell(x, y, z));
                    if (edge) total++;
                }
        assertEquals(15 * 15 * 15 - 13 * 13 * 13, total);
    }
}
