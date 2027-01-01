package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FurnitureTintTest {
    @Test
    void preservesDefaultGreenAndWhiteFlagDetails() {
        String path = "assets/harbor/items/decor/creeper_flag.json";
        byte[] raw =
                """
                {"model":{"type":"minecraft:model","model":"harbor:item/decor/creeper_flag",
                 "tints":[{"type":"minecraft:constant","value":-10042796},{"type":"minecraft:constant","value":-1}]}}
                """
                        .getBytes(StandardCharsets.UTF_8);
        byte[] changed = FurnitureTint.apply(path, raw);
        var tints =
                JsonParser.parseString(new String(changed, StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .getAsJsonObject("model")
                        .getAsJsonArray("tints");
        assertEquals("minecraft:dye", tints.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals(-10042796, tints.get(0).getAsJsonObject().get("default").getAsInt());
        assertEquals(-1, tints.get(1).getAsJsonObject().get("value").getAsInt());
        assertSame(changed, FurnitureTint.apply(path, changed));
        assertSame(raw, FurnitureTint.apply("assets/harbor/items/decor/bench.json", raw));
    }

    @Test
    void uncoloredMasksHaveNeutralDefaults() {
        String path = "assets/harbor/items/decor/summer/beach_chair.json";
        byte[] raw =
                """
                {"model":{"type":"minecraft:model","model":"harbor:item/decor/summer/beach_chair"}}
                """
                        .getBytes(StandardCharsets.UTF_8);
        var model =
                JsonParser.parseString(
                                new String(FurnitureTint.apply(path, raw), StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .getAsJsonObject("model");
        assertEquals(
                -1,
                model.getAsJsonArray("tints").get(0).getAsJsonObject().get("default").getAsInt());
        assertTrue(FurnitureTint.supports("harbor:decor/balloon/mini_hot_air_balloon"));
        assertFalse(FurnitureTint.supports("harbor:decor/bench"));
    }
}
