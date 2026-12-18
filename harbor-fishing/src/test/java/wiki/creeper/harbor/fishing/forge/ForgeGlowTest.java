package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ForgeGlowTest {
    @Test
    void jadeThroughFiveThenSilverWithTripleSparkles() {
        int[] expected = {0, 3, 3, 6, 6, 6, 9, 9, 9, 12, 12};
        for (int level = 0; level <= 10; level++) {
            var label = (net.kyori.adventure.text.TextComponent) ForgeGlow.label(level);
            var colour = label.color();
            assertNotNull(colour);
            assertEquals(level == 0 ? 0xAAAAAA : level < 6 ? 0x75FFCA : 0xCCF3FF, colour.value());
            assertEquals(
                    "+" + level + " · " + (level == 0 ? "없음" : level < 6 ? "비취빛" : "은빛"),
                    label.content());
            assertEquals(expected[level], ForgeGlow.sparkles(level));
        }
    }
}
