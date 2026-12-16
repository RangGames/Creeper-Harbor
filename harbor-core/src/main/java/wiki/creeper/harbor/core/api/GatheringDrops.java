package wiki.creeper.harbor.core.api;

import java.util.Set;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;

/** Shared drop identifiers for gathering, content checks and the quest editor (proposed). */
public final class GatheringDrops {
    public static final ItemId RAKE = ItemId.parse("item/tool/rake");

    private GatheringDrops() {}

    public static final Set<String> VANILLA =
            Set.of("minecraft:potato", "minecraft:brown_mushroom");
    public static final Set<String> MATERIALS =
            Set.of("herb", "berry", "clam", "octopus", "seaweed", "abalone", "urchin");

    public static String target(String name) {
        if (VANILLA.contains("minecraft:" + name)) return "minecraft:" + name;
        if (MATERIALS.contains(name)) return "item/material/" + name;
        throw new IllegalArgumentException("Unknown harvest: " + name);
    }

    public static boolean drops(HarborId id) {
        return VANILLA.contains(id.toString())
                || (id.namespace().equals(HarborId.DEFAULT_NAMESPACE)
                        && MATERIALS.contains(id.name())
                        && id.path().equals(target(id.name())));
    }
}
