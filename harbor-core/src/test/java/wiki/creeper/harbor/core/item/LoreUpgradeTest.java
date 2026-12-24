package wiki.creeper.harbor.core.item;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;

class LoreUpgradeTest {
    @Test
    void upgradesOnlyExactGeneratedPrefix() {
        List<Component> legacy = List.of(Component.text("설명"), Component.text("사용 5회"));
        List<Component> original =
                List.of(
                        Component.text("설명", NamedTextColor.GRAY),
                        Component.text("사용 5회"),
                        Component.text("요리사"));
        assertEquals(2, ItemManager.matchingPrefix(original, legacy));
        assertEquals(
                0,
                ItemManager.matchingPrefix(
                        List.of(Component.text("설명"), Component.text("사용 3회")), legacy));
        assertEquals(0, ItemManager.matchingPrefix(List.of(Component.text("설명")), legacy));
        assertEquals(0, ItemManager.matchingPrefix(original, List.of()));
    }
}
