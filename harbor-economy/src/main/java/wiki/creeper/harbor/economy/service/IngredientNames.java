package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.economy.content.RecipeDef;

/** Locale-aware labels shared by the stove and crafting benches. */
final class IngredientNames {
    private final HarborApi api;

    IngredientNames(HarborApi api) {
        this.api = api;
    }

    /**
     * Material name. Vanilla materials are translation keys, so they show in the client language
     * (Korean).
     */
    Component describe(RecipeDef.Ingredient ingredient) {
        ContentSnapshot snapshot = api.content().snapshot();
        return switch (ingredient) {
            case RecipeDef.Item(var id, var _) ->
                    Component.text(
                            snapshot.get(ItemDef.TYPE, id.id())
                                    .map(ItemDef::name)
                                    .orElseGet(
                                            () ->
                                                    api.messages()
                                                            .plainText("display_fallback.item")));
            case RecipeDef.Vanilla(var key, var _) -> {
                if (key.equals("minecraft:potion")) yield api.messages().get("gather.water_bottle");
                Material material = Material.matchMaterial(key);
                yield material == null
                        ? api.messages().get("display_fallback.item")
                        : Component.translatable(material.translationKey());
            }
            case RecipeDef.FishMatch match -> {
                List<String> parts = new ArrayList<>();
                if (!match.fishAny().isEmpty()) {
                    parts.add(
                            String.join(
                                    "·",
                                    match.fishAny().stream()
                                            .map(
                                                    f ->
                                                            snapshot.get(FishDef.TYPE, f.id())
                                                                    .map(FishDef::name)
                                                                    .orElseGet(
                                                                            () ->
                                                                                    api.messages()
                                                                                            .plainText(
                                                                                                    "display_fallback.fish")))
                                            .toList()));
                }
                var region = match.region();
                if (region != null) {
                    parts.add(regionName(region));
                }
                var grade = match.gradeMin();
                if (grade != null) {
                    parts.add(plain("economy.craft.grade." + grade.key()));
                }
                yield Component.text(String.join(" ", parts) + " " + plain("economy.craft.fish"));
            }
        };
    }

    String regionName(RegionId region) {
        String key = "economy.craft.region." + region.id().name();
        if (api.messages().has(key)) return plain(key);
        return api.content()
                .snapshot()
                .get(RegionDef.TYPE, region.id())
                .map(RegionDef::name)
                .orElseGet(() -> plain("world_hud.places.unknown"));
    }

    private String plain(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(api.messages().get(key));
    }
}
