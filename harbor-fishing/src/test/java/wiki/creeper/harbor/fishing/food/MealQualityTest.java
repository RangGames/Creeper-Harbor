package wiki.creeper.harbor.fishing.food;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.fishing.content.FoodBuffs;

class MealQualityTest {
    @Test
    void mealAndCookBonusesCombineWithoutChangingTheRecipe() {
        var recipe =
                new FoodBuffs.Buff(
                        new ItemId(HarborId.parse("item/food/spicy_stew")),
                        Duration.ofMinutes(10),
                        List.of(),
                        true);
        int[] seconds = {600, 420, 540, 600, 690, 780, 600};
        for (int i = 0; i < seconds.length; i++) {
            var meal = FoodRule.quality(recipe, i);
            assertEquals(seconds[i], meal.duration().toSeconds());
            assertTrue(meal.shareable());
            assertEquals(Duration.ofMillis(1250L * seconds[i]), FoodRule.duration(meal, .25));
        }
        assertEquals(600, recipe.duration().toSeconds());
    }
}
