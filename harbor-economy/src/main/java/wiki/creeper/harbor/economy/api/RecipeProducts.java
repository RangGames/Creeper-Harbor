package wiki.creeper.harbor.economy.api;

import java.util.Set;
import java.util.stream.Collectors;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.economy.content.RecipeDef;

/** Products available for activity targets. Never retains a stale content snapshot. */
public enum RecipeProducts {
    WORKSHOP,
    KITCHEN,
    INN;

    public Set<HarborId> in(ContentSnapshot snapshot) {
        var recipes = snapshot.all(RecipeDef.TYPE).values();
        var balance = snapshot.single(Balance.TYPE);
        return recipes.stream()
                .filter(
                        r ->
                                switch (this) {
                                    case WORKSHOP -> r.station() != RecipeDef.Station.COOKING;
                                    case KITCHEN -> r.station() == RecipeDef.Station.COOKING;
                                    case INN -> r.orderable(balance);
                                })
                .map(r -> r.result().id())
                .collect(Collectors.toUnmodifiableSet());
    }
}
