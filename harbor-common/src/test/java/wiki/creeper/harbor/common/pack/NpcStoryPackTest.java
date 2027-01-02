package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class NpcStoryPackTest {
    private final Map<String, byte[]> files = FxPack.files();

    private JsonObject json(String path) {
        assertTrue(files.containsKey(path), path);
        return JsonParser.parseString(new String(files.get(path), StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    @Test
    void eachChoiceHasItsOwnImageOnEveryVisibleRow() throws Exception {
        String path = "assets/harbor/textures/font/speech/keys.png";
        assertTrue(files.containsKey(path));
        var sheet = ImageIO.read(new ByteArrayInputStream(files.get(path)));
        assertEquals(84, sheet.getWidth());
        assertTrue(sheet.getHeight() <= 256);
        var providers = json("assets/harbor/font/speech/art.json").getAsJsonArray("providers");
        int row = 0;
        Set<Integer> codes = new HashSet<>();
        for (var item : providers) {
            var p = item.getAsJsonObject();
            if (!p.has("file")
                    || !"harbor:font/speech/keys.png".equals(p.get("file").getAsString())) continue;
            assertEquals(142, p.get("height").getAsInt());
            assertEquals(142 - row * 14, p.get("ascent").getAsInt());
            String keys = p.getAsJsonArray("chars").get(0).getAsString();
            assertEquals(6, keys.length());
            for (int slot = 0; slot < 6; slot++) {
                int key = keys.charAt(slot);
                assertTrue(codes.add(key));
                assertEquals(0xe160 + row * 6 + slot, key);
            }
            row++;
        }
        assertEquals(6, row);
        Set<Integer> distinct = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            int[] rgba = sheet.getRGB(i * 14, 0, 14, sheet.getHeight(), null, 0, 14);
            assertTrue(java.util.Arrays.stream(rgba).anyMatch(pixel -> pixel >>> 24 != 0));
            assertTrue(distinct.add(java.util.Arrays.hashCode(rgba)));
        }
    }

    @Test
    void reoPropAndFoleyResolveFromThePackActuallyBundledWithCore() throws Exception {
        String path = "item/story/reo_paper_boat";
        var item = json("assets/harbor/items/story/reo_paper_boat.json");
        assertEquals("harbor:" + path, item.getAsJsonObject("model").get("model").getAsString());
        var model = json("assets/harbor/models/" + path + ".json");
        assertEquals(
                "harbor:" + path, model.getAsJsonObject("textures").get("paper").getAsString());
        assertTrue(model.getAsJsonArray("elements").size() > 1);
        assertNotNull(
                ImageIO.read(
                        new ByteArrayInputStream(
                                files.get("assets/harbor/textures/" + path + ".png"))));

        var events = json("assets/harbor_cinema/sounds.json");
        assertTrue(events.has("paper"));
        for (var cue : events.entrySet()) {
            String sound =
                    cue.getValue().getAsJsonObject().getAsJsonArray("sounds").get(0).getAsString();
            assertEquals("harbor_cinema:" + cue.getKey(), sound);
            byte[] data = files.get("assets/harbor_cinema/sounds/" + cue.getKey() + ".ogg");
            assertNotNull(data, sound);
            assertEquals("OggS", new String(data, 0, 4, StandardCharsets.US_ASCII));
        }
    }
}
