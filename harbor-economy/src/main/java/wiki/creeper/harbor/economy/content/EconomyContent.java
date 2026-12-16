package wiki.creeper.harbor.economy.content;

import java.util.List;
import wiki.creeper.harbor.common.content.ContentCheck;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.type.ItemDef;

/** Economy content types. Uses no server API, so harbor-tools (CI) checks with the same code. */
public final class EconomyContent {

    public static final List<ContentType<?>> TYPES =
            List.of(ShopDef.TYPE, RecipeDef.TYPE, StationDef.TYPE, AuctionRefs.TYPE);

    /**
     * Recipe result items exist in content, recipes with a weekly limit have a fixed place, etc.
     */
    public static final ContentCheck<RecipeDef> RECIPE_CHECK =
            (recipe, check) -> {
                var result = check.snapshot().get(ItemDef.TYPE, recipe.result().id());
                if (result.isPresent()
                        && recipe.category() == RecipeDef.Category.FOOD
                        && result.get().type() != ItemDef.Type.FOOD) {
                    check.error("요리(food) 레시피의 결과는 type: food 아이템이어야 합니다: " + recipe.result());
                }
                boolean kitchen = recipe.station() == RecipeDef.Station.COOKING;
                if (kitchen != (recipe.category() == RecipeDef.Category.FOOD)) {
                    check.error("요리는 화로(cooking)에서만 만들 수 있으며 category: food여야 합니다");
                }
                if (result.isPresent()
                        && (result.get().type() == ItemDef.Type.FOOD
                                || recipe.result().id().hasPrefix("item/food/"))
                        && (!kitchen || !recipe.result().id().hasPrefix("item/food/"))) {
                    check.error("음식은 item/food/ 경로의 화로 요리여야 합니다: " + recipe.result());
                }
                for (RecipeDef.Ingredient ingredient : recipe.ingredients()) {
                    if (ingredient instanceof RecipeDef.Item(var item, var _)
                            && item.equals(recipe.result())) {
                        check.error("결과 아이템을 재료로 쓸 수 없습니다: " + item);
                    }
                }
            };

    private EconomyContent() {}
}
