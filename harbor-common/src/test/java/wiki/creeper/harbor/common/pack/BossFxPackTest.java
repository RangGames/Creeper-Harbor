package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Boss shader pack files: present, valid JSON, and every reference resolves. */
class BossFxPackTest {

    /** Vanilla includes the shaders may use. */
    private static final Set<String> VANILLA_INCLUDES =
            Set.of(
                    "minecraft:fog.glsl",
                    "minecraft:sample_lightmap.glsl",
                    "minecraft:globals.glsl",
                    "minecraft:dynamictransforms.glsl",
                    "minecraft:projection.glsl",
                    "minecraft:oit.glsl");

    private static String text(Map<String, byte[]> files, String path) {
        byte[] b = files.get(path);
        assertTrue(b != null && b.length > 0, path);
        return new String(b, StandardCharsets.UTF_8);
    }

    @Test
    void everyFileIsThere() {
        Map<String, byte[]> files = BossFxPack.files();
        for (String path : BossFxPack.FILES) {
            text(files, path);
        }
        assertTrue(files.containsKey(BossFxPack.FONT_FILE));
        assertTrue(files.containsKey(BossFxPack.TEXTURE_FILE));
    }

    @Test
    void postEffectPassesPointAtShippedShaders() {
        Map<String, byte[]> files = BossFxPack.files();
        JsonObject post =
                JsonParser.parseString(text(files, "assets/harbor/post_effect/boss_fx.json"))
                        .getAsJsonObject();
        for (JsonElement pass : post.getAsJsonArray("passes")) {
            String frag = pass.getAsJsonObject().get("fragment_shader").getAsString();
            if (frag.startsWith("harbor:")) {
                String path = "assets/harbor/shaders/" + frag.substring(7) + ".fsh";
                assertTrue(files.containsKey(path), frag);
            }
        }
        JsonObject targets = post.getAsJsonObject("targets");
        assertTrue(targets.getAsJsonObject("bus_prev").get("persistent").getAsBoolean());
    }

    @Test
    void includesResolve() {
        Map<String, byte[]> files = BossFxPack.files();
        Pattern include = Pattern.compile("#include <([a-z0-9_]+):([^>]+)>");
        for (String path : BossFxPack.FILES) {
            if (path.endsWith(".json")) {
                continue;
            }
            Matcher m = include.matcher(text(files, path));
            while (m.find()) {
                String ns = m.group(1);
                String ref = ns + ":" + m.group(2);
                if (ns.equals("minecraft")) {
                    assertTrue(VANILLA_INCLUDES.contains(ref), path + " → " + ref);
                } else {
                    String file = "assets/" + ns + "/shaders/include/" + m.group(2);
                    assertTrue(files.containsKey(file), path + " → " + ref);
                }
            }
        }
    }

    @Test
    void textShadersCarryTheBus() {
        Map<String, byte[]> files = BossFxPack.files();
        assertTrue(
                text(files, "assets/minecraft/shaders/core/text.vsh").contains("harborBus = 1.0"));
        assertTrue(
                text(files, "assets/minecraft/shaders/core/text.fsh").contains("harborBus > 0.5"));
    }

    @Test
    void fontIsOneGlyphOnAWhitePixel() throws IOException {
        Map<String, byte[]> files = BossFxPack.files();
        JsonObject font =
                JsonParser.parseString(text(files, BossFxPack.FONT_FILE)).getAsJsonObject();
        JsonObject provider = font.getAsJsonArray("providers").get(0).getAsJsonObject();
        assertEquals("", provider.getAsJsonArray("chars").get(0).getAsString());
        BufferedImage img =
                ImageIO.read(new ByteArrayInputStream(files.get(BossFxPack.TEXTURE_FILE)));
        assertEquals(1, img.getWidth());
        assertEquals(0xFFFFFFFF, img.getRGB(0, 0));
    }
}
