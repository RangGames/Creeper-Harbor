package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ForgeGlowTest {
    @Test
    void jadeThroughFiveThenSilverWithStaggeredSparkles() {
        int[] expected = {0, 18, 18, 36, 36, 36, 60, 60, 60, 90, 90};
        for (int level = 0; level <= 10; level++) {
            var label = (net.kyori.adventure.text.TextComponent) ForgeGlow.label(level);
            var colour = label.color();
            assertNotNull(colour);
            assertEquals(level == 0 ? 0xAAAAAA : level < 6 ? 0x75FFCA : 0xCCF3FF, colour.value());
            assertEquals("+" + level, label.content());
            for (int tick = 0; tick < 256; tick += 4) {
                int sum = 0;
                for (int i = 0; i < 4; i++) {
                    int n = ForgeGlow.sparkCount(level, false, tick + i, 37);
                    if (level > 0) assertTrue(n > 0 && n <= 35);
                    sum += n;
                }
                assertEquals(expected[level], sum);
            }
        }
    }

    @Test
    void cadenceVariesAcrossTicksAndPlayers() {
        var samples = new java.util.HashSet<Integer>();
        boolean distinct = false;
        int busy = 0;
        for (int tick = 0; tick < 20; tick++) {
            int count = ForgeGlow.sparkCount(10, false, tick, 8);
            samples.add(count);
            if (count != ForgeGlow.sparkCount(10, false, tick, 9)) distinct = true;
            busy += ForgeGlow.sparkCount(10, true, tick, 8);
        }
        assertTrue(distinct && samples.size() > 3);
        assertEquals(75, busy);
    }

    @Test
    void remoteParticlesAreSpreadAcrossTicks() {
        int near = 0, far = 0;
        for (int i = 0; i < 8; i++) {
            near += ForgeGlow.remoteCount(36, i);
            far += ForgeGlow.remoteCount(144, i);
            assertEquals(0, ForgeGlow.remoteCount(145, i));
        }
        assertEquals(36, near);
        assertEquals(6, far);
    }

    @Test
    void bothToolsStayAtTheGrip() {
        assertEquals(.94, ForgeGlow.gripHeight(1.8, false), .00001);
        assertEquals(.94, ForgeGlow.gripHeight(1.5, true), .00001);
        for (int i = 0; i <= 100; i++) {
            double phase = i / 100.0;
            assertTrue(Math.abs(ForgeGlow.gripOffset(false, phase)) <= .26);
            assertTrue(Math.abs(ForgeGlow.gripOffset(true, phase)) <= .18);
        }
    }
}
