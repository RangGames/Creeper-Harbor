package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class ForgeGlowTest {
    @Test
    void eachForgeLevelHasItsOwnColourAndLabel() {
        var colours = new HashSet<Integer>();
        for (int level = 0; level <= 10; level++) {
            var label = ForgeGlow.label(level);
            var colour = label.color();
            assertNotNull(colour);
            assertTrue(colours.add(colour.value()));
            assertTrue(
                    ((net.kyori.adventure.text.TextComponent) label)
                            .content()
                            .startsWith("+" + level + " · "));
        }
    }
}
