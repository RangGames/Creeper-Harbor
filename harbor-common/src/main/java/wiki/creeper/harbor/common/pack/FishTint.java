package wiki.creeper.harbor.common.pack;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;

/** Keep the source textures intact. Only shadow stacks carry a black color component. */
final class FishTint {
    private FishTint() {}

    static byte[] apply(String path, byte[] data) {
        boolean item = path.startsWith("assets/harbor/items/fish/");
        if (!path.endsWith(".json")
                || !(item || path.startsWith("assets/harbor/models/item/fish/"))) {
            return data;
        }
        var root =
                JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
        if (item) {
            var model = root.getAsJsonObject("model");
            if (model == null || model.has("tints") || !model.has("model")) return data;
            model.add(
                    "tints",
                    JsonParser.parseString(
                            "[{\"type\":\"minecraft:custom_model_data\",\"index\":0,\"default\":16777215}]"));
        } else {
            if (!root.has("elements")) return data;
            for (var part : root.getAsJsonArray("elements")) {
                var faces = part.getAsJsonObject().getAsJsonObject("faces");
                if (faces == null) continue;
                for (var entry : faces.entrySet()) {
                    var face = entry.getValue().getAsJsonObject();
                    if (!face.has("tintindex")) face.addProperty("tintindex", 0);
                }
            }
        }
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }
}
