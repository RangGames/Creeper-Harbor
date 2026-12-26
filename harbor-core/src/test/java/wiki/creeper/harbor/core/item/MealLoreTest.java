package wiki.creeper.harbor.core.item;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;

class MealLoreTest {
    @Test
    void onlyMigratesKnownEffectsOnceWithoutChangingStyleOrChef() {
        for (String dish : List.of("fjord_soup", "salmon_pot")) {
            String suffix = dish.equals("fjord_soup") ? " -50% · 10분" : " -45% · 18분";
            var chef = Component.text("요리사  Tester", NamedTextColor.YELLOW);
            var effect = Component.text("혹한 지속" + suffix, NamedTextColor.AQUA);
            var other = Component.text("기본 지속 시간 × 115%");
            var lines = new ArrayList<Component>(List.of(chef, effect, other));
            assertFalse(MealLore.update(lines, "grilled_fish"));
            assertTrue(MealLore.update(lines, dish));
            assertEquals(List.of(chef, effect.content("혹한 누적 속도" + suffix), other), lines);
            assertFalse(MealLore.update(lines, dish));
        }
    }

    @Test
    void preservesCustomNotesAndUnrelatedLines() {
        var original =
                List.<Component>of(
                        Component.text("혹한 지속 -50% · 10분 (기록)"),
                        Component.text("혹한 지속 -45% · 18분"));
        var lines = new ArrayList<>(original);
        assertFalse(MealLore.update(lines, "fjord_soup"));
        assertEquals(original, lines);
    }
}
