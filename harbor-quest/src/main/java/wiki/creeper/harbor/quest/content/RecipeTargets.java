package wiki.creeper.harbor.quest.content;

import java.util.Set;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.economy.api.RecipeProducts;

/** Loaded only if the Economy module supplied a recipe catalog. */
final class RecipeTargets {
    private RecipeTargets() {}

    static Set<HarborId> products(ContentSnapshot snapshot, String type) {
        return switch (type) {
            case "cook" -> RecipeProducts.KITCHEN.in(snapshot);
            case "inn_order" -> RecipeProducts.INN.in(snapshot);
            case "craft" -> RecipeProducts.WORKSHOP.in(snapshot);
            default -> throw new IllegalArgumentException(type);
        };
    }
}
