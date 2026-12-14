package wiki.creeper.harbor.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The committed HUD atlas is what the generator makes, and the shader kit (fx_hud_kit.glsl) agrees
 * on its layout.
 */
class HudAtlasTest {

    private static final Path PACK = Path.of("../harbor-common/src/main/resources/harbor-pack");
    private static final Path PNG = PACK.resolve("assets/harbor/textures/effect/fx_hud.png");

    private static Map<String, String> glslConsts() throws IOException {
        String src =
                Files.readString(
                        PACK.resolve("assets/harbor/shaders/include/fx_hud_kit.glsl"),
                        StandardCharsets.UTF_8);
        Map<String, String> out = new HashMap<>();
        Matcher m = Pattern.compile("const (?:int|float) ([A-Z0-9_]+) = (-?[0-9.]+);").matcher(src);
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    @Test
    void committedAtlasIsUpToDate() throws IOException {
        BufferedImage committed = ImageIO.read(PNG.toFile());
        assertNotNull(committed);
        BufferedImage made = HudAtlas.render();
        assertEquals(made.getWidth(), committed.getWidth());
        assertEquals(made.getHeight(), committed.getHeight());
        for (int y = 0; y < made.getHeight(); y++) {
            for (int x = 0; x < made.getWidth(); x++) {
                if (made.getRGB(x, y) != committed.getRGB(x, y)) {
                    throw new AssertionError(
                            "fx_hud.png is stale at " + x + "," + y + ": run ./gradlew hudAtlas");
                }
            }
        }
    }

    /**
     * The HUD draws pixel art and its font from the UI atlas (fx_ui.png, fx_hud_pixel.glsl): both
     * post effects bind it at its real size, filtered (the font uses hardware bilinear taps; the
     * sprites read it with texelFetch, which never filters).
     */
    @Test
    void postEffectsDeclareTheUiAtlas() throws IOException {
        BufferedImage ui =
                ImageIO.read(PACK.resolve("assets/harbor/textures/effect/fx_ui.png").toFile());
        assertNotNull(ui);
        for (String name : new String[] {"fx.json", "fx_lite.json"}) {
            String json =
                    Files.readString(
                            PACK.resolve("assets/harbor/post_effect/" + name),
                            StandardCharsets.UTF_8);
            Matcher m =
                    Pattern.compile(
                                    "\"sampler_name\": \"Ui\",\\s*\"location\": \"harbor:fx_ui\",\\s*\"width\": (\\d+),\\s*\"height\": (\\d+),\\s*\"bilinear\": true")
                            .matcher(json);
            assertTrue(m.find(), name + " Ui sampler");
            assertEquals(ui.getWidth(), Integer.parseInt(m.group(1)), name);
            assertEquals(ui.getHeight(), Integer.parseInt(m.group(2)), name);
        }
    }

    @Test
    void shaderLayoutMatches() throws IOException {
        Map<String, String> c = glslConsts();
        assertEquals(HudAtlas.COLS, Integer.parseInt(c.get("HUD_ATLAS_COLS")));
        assertEquals(HudAtlas.ROWS, Integer.parseInt(c.get("HUD_ATLAS_ROWS")));
        assertEquals(HudAtlas.LETTERS, Integer.parseInt(c.get("HUD_G_A")));
        assertEquals(HudAtlas.index('%'), Integer.parseInt(c.get("HUD_G_PERCENT")));
        assertEquals(HudAtlas.index('x'), Integer.parseInt(c.get("HUD_G_TIMES")));
        assertEquals(HudAtlas.index('/'), Integer.parseInt(c.get("HUD_G_SLASH")));
        assertEquals(HudAtlas.index(':'), Integer.parseInt(c.get("HUD_G_COLON")));
        assertEquals(HudAtlas.index('+'), Integer.parseInt(c.get("HUD_G_PLUS")));
        assertEquals(HudAtlas.index('!'), Integer.parseInt(c.get("HUD_G_BANG")));
        assertEquals(HudAtlas.RANGE, Double.parseDouble(c.get("HUD_RANGE")), 1e-9);
        assertEquals(HudAtlas.BOX_Y0, Double.parseDouble(c.get("HUD_BOX_Y0")), 1e-9);
        assertEquals(HudAtlas.GRID_Y * 6, Double.parseDouble(c.get("HUD_BOX_H")), 1e-9);
    }

    @Test
    void glyphIndices() {
        assertEquals(0, HudAtlas.index('0'));
        assertEquals(9, HudAtlas.index('9'));
        assertEquals(HudAtlas.LETTERS + 25, HudAtlas.index('Z'));
        assertEquals(-1, HudAtlas.index('a'));
        assertTrue(HudAtlas.glyphCount() <= HudAtlas.COLS * HudAtlas.ROWS);
    }
}
