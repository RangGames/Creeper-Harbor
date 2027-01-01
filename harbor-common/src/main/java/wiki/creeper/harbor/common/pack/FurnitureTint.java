package wiki.creeper.harbor.common.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/** Shared allowlist of furniture models with an authored dye mask on tint index zero. */
public final class FurnitureTint {
    private static final String ITEMS = "assets/harbor/items/decor/";
    private static final Set<String> MODELS =
            Set.of(
                    "harbor:decor/balloon/happy_ghast_hot_air_balloon",
                    "harbor:decor/balloon/hot_air_balloon",
                    "harbor:decor/balloon/hot_air_balloon_creeper",
                    "harbor:decor/balloon/mini_hot_air_balloon",
                    "harbor:decor/creeper_flag",
                    "harbor:decor/creeper_plushie",
                    "harbor:decor/ice_cream/ice_cream_signage",
                    "harbor:decor/ice_cream/ice_cream_tray",
                    "harbor:decor/ice_cream/ice_cream_truck",
                    "harbor:decor/large_creeper_plushie",
                    "harbor:decor/summer/beach_ball",
                    "harbor:decor/summer/beach_bucket",
                    "harbor:decor/summer/beach_chair",
                    "harbor:decor/summer/beach_shell",
                    "harbor:decor/summer/beach_stall",
                    "harbor:decor/summer/beach_stool",
                    "harbor:decor/summer/beach_table",
                    "harbor:decor/summer/beach_towel",
                    "harbor:decor/summer/beach_umbrella",
                    "harbor:decor/summer/coconut",
                    "harbor:decor/summer/cooler",
                    "harbor:decor/summer/drift_bottle",
                    "harbor:decor/summer/fish_net",
                    "harbor:decor/summer/hermit_crab_plushie",
                    "harbor:decor/summer/life_ring",
                    "harbor:decor/summer/mermaid_statue",
                    "harbor:decor/summer/octopus_plushie",
                    "harbor:decor/summer/parfait",
                    "harbor:decor/summer/potted_palm_tree",
                    "harbor:decor/summer/small_sand_castle",
                    "harbor:decor/summer/soda",
                    "harbor:decor/summer/starfish",
                    "harbor:decor/summer/surfboard");

    private FurnitureTint() {}

    public static boolean supports(String model) {
        return MODELS.contains(model);
    }

    static byte[] apply(String path, byte[] bytes) {
        if (!path.startsWith(ITEMS)
                || !path.endsWith(".json")
                || !supports("harbor:decor/" + path.substring(ITEMS.length(), path.length() - 5)))
            return bytes;
        var root =
                JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        var model = root.getAsJsonObject("model");
        if (model == null || !model.has("model")) return bytes;
        JsonArray tints = model.getAsJsonArray("tints");
        if (tints == null) {
            tints = new JsonArray();
            model.add("tints", tints);
        }
        int fallback = -1;
        if (!tints.isEmpty()) {
            var original = tints.get(0).getAsJsonObject();
            if (!"minecraft:constant".equals(original.get("type").getAsString())) return bytes;
            fallback = original.get("value").getAsInt();
        }
        var dye = new JsonObject();
        dye.addProperty("type", "minecraft:dye");
        dye.addProperty("default", fallback);
        if (tints.isEmpty()) tints.add(dye);
        else tints.set(0, dye);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }
}
