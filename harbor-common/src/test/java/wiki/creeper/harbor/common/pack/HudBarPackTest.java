package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class HudBarPackTest {
    @Test
    void healthAndFoodCanExtendInwardWithoutStretchingTheirCaps() throws IOException {
        String shader =
                new String(
                        FxPack.resource("assets/minecraft/shaders/core/position_tex_color.vsh"),
                        StandardCharsets.UTF_8);
        assertTrue(shader.contains("HB_BAR_WIDTH = 88.0"));
        assertTrue(shader.contains("HB_BAR_TEXTURE_WIDTH = 78.0"));
        assertTrue(shader.contains("food ? cx + 1.0 : cx - 89.0"));

        String hud = "assets/minecraft/textures/gui/sprites/hud/";
        int roles = 0;
        for (String path : FxPack.FILES) {
            if (!path.startsWith(hud) || !path.endsWith(".png")) continue;
            String name = path.substring(hud.length());
            boolean heart = name.startsWith("heart/") && !name.startsWith("heart/vehicle_");
            if (!heart && !name.startsWith("food_")) continue;
            var image = ImageIO.read(new ByteArrayInputStream(FxPack.resource(path)));
            assertEquals(80, image.getWidth(), path);
            assertEquals(14, image.getHeight(), path);
            int role = heart ? 1 : 4;
            if (name.contains("full")) role++;
            if (name.contains("half")) role += 2;
            roles |= 1 << role;
            for (int c = 0; c < 4; c++) {
                int marker = image.getRGB((c & 1) * 79, (c >> 1) * 13);
                assertEquals(0xFDD70000 | (role << 8) | c, marker, path);
            }

            // The two centre quads span source columns [36, 42) after the marker border.
            for (int y = 1; y <= 12; y++) {
                for (int x = 37; x <= 42; x++) {
                    assertEquals(image.getRGB(40, y), image.getRGB(x, y), path);
                }
            }
        }
        assertEquals(0b1111110, roles, "empty, full and half for both bars");
    }
}
