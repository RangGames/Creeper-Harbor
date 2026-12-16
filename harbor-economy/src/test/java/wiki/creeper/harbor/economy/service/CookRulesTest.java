package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class CookRulesTest {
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
