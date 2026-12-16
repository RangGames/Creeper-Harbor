package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.economy.content.RecipeDef;

class CookRulesTest {
    @Test
    void partialSelectionRejectsExcessEvenWithOtherIngredientsMissing() {
        var needs =
                List.of(
                        new CraftMath.Need(new RecipeDef.Vanilla("minecraft:potato", 2), 2),
                        new CraftMath.Need(new RecipeDef.Vanilla("minecraft:sugar", 1), 1));
        var one = new CraftMath.Slot(0, null, "minecraft:potato", 1);
        var two = new CraftMath.Slot(1, null, "minecraft:potato", 2);
        var sugar = new CraftMath.Slot(2, null, "minecraft:sugar", 1);
        assertTrue(CraftMath.fits(needs, List.of(one), i -> Optional.empty()));
        assertTrue(CraftMath.fits(needs, List.of(sugar, one), i -> Optional.empty()));
        assertFalse(CraftMath.fits(needs, List.of(one, two), i -> Optional.empty()));
        assertTrue(CraftMath.allocate(needs, List.of(one, sugar), i -> Optional.empty()).isEmpty());
        assertEquals(
                Map.of(1, 2, 2, 1),
                CraftMath.allocate(needs, List.of(sugar, two), i -> Optional.empty())
                        .orElseThrow());
    }

    @Test
    void allMethodsCanScorePerfectly() {
        for (var method : CookRules.Method.values()) {
            var round = new CookRules.Round(method);
            for (int i = 0; i < 300 && !round.done(); i++) {
                if (!method.heat() && round.distance() <= 3 && round.last != round.round()) {
                    assertTrue(round.press());
                    assertFalse(round.press());
                }
                round.advance(round.position() < method.target(round.round()));
            }
            assertTrue(round.done());
            assertFalse(round.press());
            assertEquals(1, round.performance(), .001, method.label);
            assertTrue(round.presses > 0);
        }
    }

    @Test
    void idlePlayerNeverSpendsIngredients() {
        for (var method : CookRules.Method.values()) {
            var game = new CookRules.Round(method);
            while (!game.done()) game.advance(false);
            assertEquals(0, game.presses);
        }
    }

    @Test
    void failedFlipCannotBeRepeatedUntilNextTurn() {
        var game = new CookRules.Round(CookRules.Method.GRILL);
        assertTrue(game.press());
        for (int i = 0; i < 42; i++) {
            assertFalse(game.press());
            game.advance(false);
        }
        assertTrue(game.press());
        assertEquals(0, game.score);
    }

    @Test
    void accessibleFourStarFishCanProduceAMasterDish() {
        assertEquals(5, CookRules.stars(4, 1, 50));
        assertEquals(1, CookRules.stars(1, 0, 1));
        assertEquals(3, CookRules.stars(3, .5, 25));
        assertEquals(1, CookRules.level(0));
        assertEquals(10, CookRules.level(17));
        assertEquals(50, CookRules.level(10000));
    }

    @Test
    void configuredDishIsResolvedByRecipe() {
        var balance =
                Balance.of(
                        Map.of(
                                "kitchen.recipes.test.method",
                                "boil",
                                "kitchen.recipes.test.level",
                                "12"));
        var dish = CookRules.Dish.of(balance, "test");
        assertEquals(12, dish.required());
        assertEquals(CookRules.Method.BOIL, dish.method());
    }
}
