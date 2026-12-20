package wiki.creeper.harbor.economy.service;

import java.util.*;
import org.bukkit.event.*;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.economy.content.RecipeDef;

public final class RecipeLabels implements Listener {
    @EventHandler
    public void reload(ContentReloadedEvent e) {
        publish(e.snapshot());
    }

    public boolean hasCookingBadge(org.bukkit.inventory.ItemStack item) {
        var lore = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.LORE);
        if (lore == null) return false;
        var text =
                lore.lines().stream()
                        .map(
                                line ->
                                        net.kyori.adventure.text.serializer.plain
                                                .PlainTextComponentSerializer.plainText()
                                                .serialize(line))
                        .filter(wiki.creeper.harbor.core.item.UsageTags::managedText)
                        .toList();
        return text.size() == 1
                && wiki.creeper.harbor.core.item.UsageTags.currentBadge(text.getFirst())
                && text.getFirst().contains("#요리");
    }

    public void publish(ContentSnapshot snapshot) {
        Map<String, Set<String>> tags = new HashMap<>();
        for (var recipe : snapshot.all(RecipeDef.TYPE).values()) {
            String tag =
                    switch (recipe.category()) {
                        case FOOD -> "요리";
                        case BOAT -> "선박";
                        case GEAR -> "장비제작";
                        case TRAP -> "통발";
                        case BAIT -> "미끼";
                        default -> "제작";
                    };
            for (var ingredient : recipe.ingredients()) {
                String key =
                        switch (ingredient) {
                            case RecipeDef.Vanilla v -> v.key();
                            case RecipeDef.Item i ->
                                    snapshot.get(ItemDef.TYPE, i.item().id())
                                            .map(ItemDef::model)
                                            .orElse("");
                            case RecipeDef.FishMatch f -> {
                                if (recipe.category() == RecipeDef.Category.FOOD) {
                                    for (var fish :
                                            snapshot.all(
                                                            wiki.creeper.harbor.common.content.type
                                                                    .FishDef.TYPE)
                                                    .values()) {
                                        if ((f.gradeMin() == null
                                                        || fish.grade().isAtLeast(f.gradeMin()))
                                                && (f.fishAny().isEmpty()
                                                        || f.fishAny().contains(fish.id()))
                                                && (f.region() == null
                                                        || fish.region().equals(f.region()))
                                                && !fish.model().isBlank())
                                            tags.computeIfAbsent(
                                                            fish.model(),
                                                            k -> new LinkedHashSet<>())
                                                    .add(tag);
                                    }
                                }
                                yield "";
                            }
                        };
                if (!key.isBlank()) tags.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(tag);
            }
        }
        for (String key : List.of("minecraft:potato", "minecraft:brown_mushroom"))
            tags.computeIfAbsent(key, k -> new LinkedHashSet<>()).add("요리");
        for (String key :
                List.of(
                        "minecraft:iron_ingot",
                        "minecraft:oak_planks",
                        "minecraft:string",
                        "harbor:material/coral_fragment",
                        "harbor:material/deep_crystal",
                        "harbor:material/boss_scale"))
            tags.computeIfAbsent(key, k -> new LinkedHashSet<>()).add("선박");
        for (String key : List.of("minecraft:iron_nugget", "harbor:material/boss_scale"))
            tags.computeIfAbsent(key, k -> new LinkedHashSet<>()).add("제련");
        wiki.creeper.harbor.core.item.UsageTags.publish(tags);
    }
}
