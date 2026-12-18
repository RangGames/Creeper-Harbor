package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ForgeGlowTest {
    @Test
    void jadeThroughFiveThenSilverWithBatchedSparkles() {
        int[] expected = {0, 18, 18, 36, 36, 36, 60, 60, 60, 90, 90};
        for (int level = 0; level <= 10; level++) {
            var label = (net.kyori.adventure.text.TextComponent) ForgeGlow.label(level);
            var colour = label.color();
            assertNotNull(colour);
            assertEquals(level == 0 ? 0xAAAAAA : level < 6 ? 0x75FFCA : 0xCCF3FF, colour.value());
            assertEquals("+" + level, label.content());
            assertEquals(
                    expected[level], ForgeGlow.clusters(level) * ForgeGlow.density(level, false));
        }
    }

    @Test
    void remoteParticlesStayWithinEachViewersAllowance() {
        int left = 8;
        for (int i = 0; i < 100; i++) left -= ForgeGlow.remoteClusters(9, left, false);
        assertEquals(0, left);
        assertEquals(1, ForgeGlow.remoteClusters(9, 1, false));
        assertEquals(1, ForgeGlow.remoteClusters(64, 8, false));
        assertEquals(0, ForgeGlow.remoteClusters(145, 8, false));
        assertEquals(0, ForgeGlow.remoteClusters(1, 8, true));
        assertEquals(15, ForgeGlow.clusters(10) * ForgeGlow.density(10, true));
    }

    @Test
    void bothToolsStayAtTheGrip() {
        for (int i = 0; i <= 100; i++) {
            double phase = i / 100.0;
            assertTrue(Math.abs(ForgeGlow.gripOffset(false, phase)) <= .26);
            assertTrue(Math.abs(ForgeGlow.gripOffset(true, phase)) <= .18);
        }
    }
}
