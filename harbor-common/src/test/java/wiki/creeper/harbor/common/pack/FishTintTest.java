package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FishTintTest {
    @Test
    void shadowColorIsOptInAndCoversRigFaces() {
        byte[] item =
                """
            {"model":{"type":"minecraft:model","model":"harbor:item/fish/a/body"}}
            """
                        .getBytes(StandardCharsets.UTF_8);
        var tinted = FishTint.apply("assets/harbor/items/fish/a/body.json", item);
        var tint =
                JsonParser.parseString(new String(tinted, StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .getAsJsonObject("model")
                        .getAsJsonArray("tints")
                        .get(0)
                        .getAsJsonObject();
        assertEquals("minecraft:custom_model_data", tint.get("type").getAsString());
        assertEquals(0xffffff, tint.get("default").getAsInt());
        assertEquals(0, tint.get("index").getAsInt());
        assertSame(item, FishTint.apply("assets/harbor/items/tool/a.json", item));

        byte[] body =
                """
            {"elements":[{"faces":{"north":{},"up":{}}}]}
            """
                        .getBytes(StandardCharsets.UTF_8);
        var part = FishTint.apply("assets/harbor/models/item/fish/a/body.json", body);
        var faces =
                JsonParser.parseString(new String(part, StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .getAsJsonArray("elements")
                        .get(0)
                        .getAsJsonObject()
                        .getAsJsonObject("faces");
        for (var entry : faces.entrySet()) {
            assertEquals(0, entry.getValue().getAsJsonObject().get("tintindex").getAsInt());
        }
    }
}
