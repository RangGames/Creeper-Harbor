package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class ForgeGlowTest {
    @Test
    void existingRodsAndNetsGetOneStableSuffixAcrossUpgrades() {
        var base = Component.text("Rod", net.kyori.adventure.text.format.NamedTextColor.GOLD);
        var rod = ForgeGlow.forgedName(base, 10);
        assertEquals(base.append(Component.space()).append(ForgeGlow.label(10)), rod);
        assertSame(rod, ForgeGlow.forgedName(rod, 10));
        for (String old : new String[] {"+5", "+5 · Jade"}) {
            var oldNet =
                    base.append(Component.space())
                            .append(
                                    Component.text(
                                            old,
                                            net.kyori.adventure.text.format.NamedTextColor.GREEN));
            assertEquals(rod, ForgeGlow.forgedName(oldNet, 10));
        }
        for (int level : new int[] {1, 5, 6, 10, 15, 20}) {
            assertEquals(ForgeGlow.label(1).color(), ForgeGlow.label(level).color());
            assertEquals(
                    base.append(Component.space()).append(ForgeGlow.label(level)),
                    ForgeGlow.forgedName(rod, level));
        }
    }

    @Test
    void shaderKeyPreservesColourAndScale() {
        for (int level : new int[] {1, 5, 6, 10}) {
            for (int n = 20; n <= 70; n++) {
                var original = ForgeGlow.sparkColor(level, n / 100f, false);
                var sky = ForgeGlow.sparkColor(level, n / 100f, true);
                assertEquals(original.asRGB(), sky.asRGB());
                assertEquals(n, original.getAlpha());
                assertEquals(n + 80, sky.getAlpha());
            }
        }
        assertEquals(0x1475FFCA, ForgeGlow.sparkColor(5, .20f, false).asARGB());
        assertEquals(0x46CCF3FF, ForgeGlow.sparkColor(6, .70f, false).asARGB());
    }

    @Test
    void mixSparkSizesAndReduceAccentsInMotion() {
        int small = 0, medium = 0, accent = 0;
        for (int i = 0; i < 100; i++) {
            float roll = (i + .5f) / 100;
            float size = ForgeGlow.sparkSize(roll, false, false);
            if (size <= .30f) small++;
            else if (size >= .35f && size <= .50f) medium++;
            else if (size >= .55f && size <= .70f) accent++;
            assertTrue(ForgeGlow.sparkSize(roll, true, false) <= .55f);
            assertTrue(ForgeGlow.sparkSize(roll, false, true) <= .30f);
        }
        assertArrayEquals(new int[] {50, 35, 15}, new int[] {small, medium, accent});
    }

    @Test
    void uniformLevelLabelsWithStaggeredSparkles() {
        int[] expected = {0, 18, 18, 36, 36, 36, 60, 60, 60, 90, 90};
        for (int level = 0; level <= 10; level++) {
            var label = (net.kyori.adventure.text.TextComponent) ForgeGlow.label(level);
            var colour = label.color();
            assertNotNull(colour);
            assertEquals(0xCCF3FF, colour.value());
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
    void gripIsContinuousThroughThePalmAndStopsBeforeTheRim() {
        for (boolean rod : new boolean[] {false, true}) {
            double half = rod ? .5 : 7.0 / 16;
            assertTrue(ForgeGlow.gripOffset(rod, 0) < -half);
            assertEquals(rod ? .39 : .22, ForgeGlow.gripOffset(rod, 1), 1e-8);
            assertTrue(ForgeGlow.gripOffset(rod, .7) > 0);
            assertTrue(ForgeGlow.gripForward(rod, -half) < 0);
            assertEquals(.312, ForgeGlow.gripForward(rod, 0), .001);
            assertEquals(rod ? .774 : .772, ForgeGlow.gripHeight(1.8, false, rod, 0), .001);
            double rise =
                    ForgeGlow.gripHeight(1.8, false, rod, half)
                            - ForgeGlow.gripHeight(1.8, false, rod, -half);
            double run = ForgeGlow.gripForward(rod, half) - ForgeGlow.gripForward(rod, -half);
            assertEquals(rod ? 34.83 : 18, Math.toDegrees(Math.atan2(rise, run)), .001);
            assertEquals(rod ? .734 : .732, ForgeGlow.gripHeight(1.5, true, rod, 0), .001);
            double previous = ForgeGlow.gripOffset(rod, 0);
            for (int i = 1; i <= 100; i++) {
                double current = ForgeGlow.gripOffset(rod, i / 100.0);
                assertTrue(current > previous && current - previous < .012);
                previous = current;
            }
        }
    }

    @Test
    void keepNetGlintsNearTheHandleFromBelowWithoutChangingRods() {
        assertEquals(-.45, ForgeGlow.gripOffset(false, 0), 1e-8);
        assertEquals(-.55, ForgeGlow.gripOffset(true, 0), 1e-8);
        for (double sign : new double[] {-1, 1}) {
            assertEquals(sign * .030, ForgeGlow.normalOffset(false, 0, sign), 1e-8);
            assertEquals(sign * .054, ForgeGlow.normalOffset(false, 1, sign), 1e-8);
            assertEquals(sign * .094, ForgeGlow.normalOffset(true, 1, sign), 1e-8);
        }
    }

    @Test
    void samplingCoversTheRearCenterAndFrontWithoutRaisingParticleCounts() {
        for (int count = 1; count <= 35; count++) {
            int samples = ForgeGlow.samples(count, false);
            assertTrue(samples <= 3 && samples <= count);
            assertEquals(1, ForgeGlow.samples(count, true));
            boolean[] bins = new boolean[10];
            for (int tick = 0; tick < 89; tick++) {
                int total = 0;
                for (int i = 0; i < samples; i++) {
                    total += count / samples + (i < count % samples ? 1 : 0);
                    double along =
                            ForgeGlow.sampleAlong(true, i, samples, (tick * 34 % 89) / 89.0, -.2);
                    bins[(int) ((along + .55) * 10)] = true;
                }
                assertEquals(count, total);
            }
            for (boolean covered : bins) assertTrue(covered);
        }
    }
}
