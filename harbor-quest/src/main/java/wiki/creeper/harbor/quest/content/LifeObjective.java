package wiki.creeper.harbor.quest.content;

import java.util.Set;
import java.util.function.Predicate;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.GatheringDrops;

/** Shared target rules for content validation and the in-game objective picker. */
public final class LifeObjective {
    private LifeObjective() {}

    public static final Set<String> TYPES =
            Set.of(
                    "cook",
                    "craft",
                    "eat",
                    "inn_order",
                    "gather",
                    "gather_pair",
                    "sell",
                    "auction_buy");
    public static final Set<String> VANILLA_GATHER = GatheringDrops.VANILLA;

    /** Only consult the optional Economy API on servers that registered its recipes. */
    public static Predicate<HarborId> available(ContentSnapshot snapshot, String type) {
        if (snapshot.typeNames().contains("recipe")) {
            switch (type) {
                case "craft", "cook", "inn_order" -> {
                    return RecipeTargets.products(snapshot, type)::contains;
                }
                default -> {}
            }
        }
        return id -> accepts(type, Target.id(id));
    }

    static boolean reachable(ContentSnapshot snapshot, Objective objective) {
        if (!TYPES.contains(objective.type())) return true;
        var id = objective.target().id();
        return id == null || available(snapshot, objective.type()).test(id);
    }

    public static boolean accepts(String type, Target target) {
        if (target.kind() == Target.Kind.ANY) return true;
        HarborId id = target.id();
        if (target.kind() != Target.Kind.ID || id == null) return false;
        return switch (type) {
            case "cook", "eat", "inn_order" -> id.hasPrefix("item/food/");
            case "gather" -> GatheringDrops.drops(id);
            case "craft" -> id.hasPrefix("item/") && !id.hasPrefix("item/food/");
            default -> false;
        };
    }
}
