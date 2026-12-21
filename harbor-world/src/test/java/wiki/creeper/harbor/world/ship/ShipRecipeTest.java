package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.world.content.ShipRecipe.Part.*;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.world.content.ShipDef;
import wiki.creeper.harbor.world.content.ShipRecipe;
import wiki.creeper.harbor.world.content.ShipRecipe.Stock;

class ShipRecipeTest {
    private static final ShipRecipe ICE =
            new ShipRecipe(15000, Map.of(OAK_PLANKS, 35, IRON_INGOT, 12, CORAL_FRAGMENT, 1));

    @Test
    void productionRecipesKeepPurchaseAndUnlocks() {
        ContentLoader loader = new ContentLoader();
        loader.register(ShipDef.TYPE);
        var result = loader.load(Path.of("..", "content"));
        if (!(result instanceof Result.Ok<ContentSnapshot, ValidationErrors>(var data))) {
            fail(result.toString());
            return;
        }
        assertNull(data.get(ShipDef.TYPE, HarborId.parse("ship/rowboat")).orElseThrow().craft());
        var trawler = data.get(ShipDef.TYPE, HarborId.parse("ship/harbor_trawler")).orElseThrow();
        assertEquals(8000, trawler.price());
        assertEquals(
                new ShipRecipe(4000, Map.of(OAK_PLANKS, 30, IRON_INGOT, 5, STRING, 3)),
                trawler.craft());
        var ice = data.get(ShipDef.TYPE, HarborId.parse("ship/icebreaker")).orElseThrow();
        assertEquals(25000, ice.price());
        assertEquals(List.of("story/ch4_done"), ice.requires().flags());
        assertEquals(ICE, ice.craft());
        var explorer = data.get(ShipDef.TYPE, HarborId.parse("ship/ocean_explorer")).orElseThrow();
        assertEquals(60000, explorer.price());
        assertEquals(50, explorer.requires().level());
        assertEquals(2, explorer.requires().jobTier());
        assertEquals(
                new ShipRecipe(
                        36000,
                        Map.of(OAK_PLANKS, 45, IRON_INGOT, 16, GOLD_INGOT, 8, CORAL_FRAGMENT, 2)),
                explorer.craft());
    }

    @Test
    void takesOnlyTheRequiredAmountAcrossSlots() {
        var plan =
                ICE.plan(
                        List.of(
                                new Stock(0, OAK_PLANKS, 20),
                                new Stock(3, IRON_INGOT, 18),
                                new Stock(6, OAK_PLANKS, 24),
                                new Stock(8, CORAL_FRAGMENT, 2),
                                new Stock(23, OAK_PLANKS, 1)));
        assertTrue(plan.ready());
        assertEquals(45, plan.counts().get(OAK_PLANKS));
        assertEquals(
                List.of(
                        new Stock(0, OAK_PLANKS, 20),
                        new Stock(3, IRON_INGOT, 12),
                        new Stock(6, OAK_PLANKS, 15),
                        new Stock(8, CORAL_FRAGMENT, 1)),
                plan.withdrawals());
    }

    @Test
    void recountAfterConfirmationDoesNotPartiallyCharge() {
        var initial =
                List.of(
                        new Stock(1, OAK_PLANKS, 35),
                        new Stock(2, IRON_INGOT, 12),
                        new Stock(3, CORAL_FRAGMENT, 1));
        assertTrue(ICE.plan(initial).ready());
        var missing = ICE.plan(initial.subList(0, 2));
        assertFalse(missing.ready());
        assertTrue(missing.withdrawals().isEmpty());
        assertTrue(ICE.plan(List.of()).withdrawals().isEmpty());
    }

    @Test
    void expeditionNeedsBothCoralAndGoldIngots() {
        var recipe =
                new ShipRecipe(
                        36000,
                        Map.of(OAK_PLANKS, 45, IRON_INGOT, 16, GOLD_INGOT, 8, CORAL_FRAGMENT, 2));
        for (int gold = 7; gold <= 9; gold++) {
            for (int coral = 1; coral <= 3; coral++) {
                var plan =
                        recipe.plan(
                                List.of(
                                        new Stock(0, OAK_PLANKS, 45),
                                        new Stock(1, IRON_INGOT, 16),
                                        new Stock(2, GOLD_INGOT, gold),
                                        new Stock(3, CORAL_FRAGMENT, coral)));
                assertEquals(gold >= 8 && coral >= 2, plan.ready());
                assertEquals(plan.ready() ? 4 : 0, plan.withdrawals().size());
            }
        }
    }
}
