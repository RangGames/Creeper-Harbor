package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

class InventoryTextTest {
    private static String asset(String name) throws IOException {
        try (var in =
                Objects.requireNonNull(
                        InventoryTextTest.class.getResourceAsStream("/harbor-pack/" + name),
                        name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shippedNamesAndScoreBaselinesMatchThePack() throws IOException {
        var index = asset("index.txt").lines().collect(java.util.stream.Collectors.toSet());
        var sizes = Map.of("compact", 6f, "name", 5f, "short", 4f, "narrow", 3.5f);
        for (int y : new int[] {28, 46, 64, 82, 100, 78}) {
            for (var size : sizes.entrySet()) {
                assertFont(index, size.getKey(), size.getValue(), y);
            }
            if (y != 78) assertFont(index, "compact", 6f, y + 6);
        }
    }

    private static void assertFont(java.util.Set<String> index, String type, float size, int y)
            throws IOException {
        String file = "assets/harbor/font/inventory/" + type + "_" + y + ".json";
        assertTrue(index.contains(file), file);
        var provider =
                JsonParser.parseString(asset(file))
                        .getAsJsonObject()
                        .getAsJsonArray("providers")
                        .get(0)
                        .getAsJsonObject();
        assertEquals("minecraft:pretendard_small.ttf", provider.get("file").getAsString());
        assertEquals(8, provider.get("oversample").getAsInt());
        assertEquals(size, provider.get("size").getAsFloat());
        assertEquals(y - 12 - size / 2, provider.getAsJsonArray("shift").get(1).getAsFloat());
    }

    @Test
    void roundingDoesNotAccumulateAcrossLongLists() throws IOException {
        var moves =
                JsonParser.parseString(asset("assets/harbor/font/waypoint.json"))
                        .getAsJsonObject()
                        .getAsJsonArray("providers")
                        .get(0)
                        .getAsJsonObject()
                        .getAsJsonObject("advances");
        var layer = new InventoryText();
        var face = InventoryText.Face.COMPACT;
        for (int i = 0; i < 100; i++)
            layer.draw(i % 2 == 0 ? 53 : 140, 28, "ABC_Sea", 0xffffff, face, false, false);
        float pen = 8;
        int labels = 0;
        for (var node : layer.build().iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (!(node instanceof TextComponent t) || t.content().isEmpty()) continue;
            if (GlyphText.SPACE_FONT.equals(t.font())) {
                for (char c : t.content().toCharArray())
                    pen += moves.get(String.valueOf(c)).getAsFloat();
            } else {
                float width = face.width(t.content());
                assertEquals(labels++ % 2 == 0 ? 53f : 140f, pen + width / 2, 0.25f);
                pen += width;
            }
        }
        assertEquals(100, labels);
        assertEquals(8f, pen, 0.25f);
    }
}
