package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class PortMenuTest {
    private static InputStream file(String path) {
        return Objects.requireNonNull(
                PortMenuTest.class.getResourceAsStream("/harbor-pack/" + path), path);
    }

    private static BufferedImage image(String path) throws IOException {
        try (var in = file("assets/harbor/textures/font/" + path + ".png")) {
            return ImageIO.read(in);
        }
    }

    @Test
    void everyFrameFitsTheAtlasAndKeepsTheChestOrigin() throws IOException {
        try (var json = file("assets/harbor/font/port.json");
                var list = file("index.txt")) {
            String index = new String(list.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(index.contains("assets/harbor/font/port.json"));
            var providers =
                    JsonParser.parseString(new String(json.readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject()
                            .getAsJsonArray("providers");
            var spaces = providers.get(0).getAsJsonObject().getAsJsonObject("advances");
            for (var frame : PortMenu.Frame.values()) {
                var title = (TextComponent) PortMenu.panel(frame, "", "");
                int pen = 8;
                int piece = 0;
                for (char ch : title.content().toCharArray()) {
                    String key = String.valueOf(ch);
                    if (spaces.has(key)) {
                        pen += spaces.get(key).getAsInt();
                        continue;
                    }
                    int provider = ch == '\ue004' ? 15 : 1 + (ch - 0xe100) / 3;
                    var props = providers.get(provider).getAsJsonObject();
                    String chars = props.getAsJsonArray("chars").get(0).getAsString();
                    int col = chars.indexOf(ch);
                    assertTrue(col >= 0);
                    String name =
                            "port/"
                                    + (piece == 6
                                            ? "inventory"
                                            : frame.name().toLowerCase(Locale.ROOT)
                                                    + "_"
                                                    + piece / 3);
                    assertEquals("harbor:font/" + name + ".png", props.get("file").getAsString());
                    assertTrue(index.contains("assets/harbor/textures/font/" + name + ".png"));
                    var bitmap = image(name);
                    int width = bitmap.getWidth() / chars.length();
                    int height = props.get("height").getAsInt();
                    assertTrue(width <= 256 && bitmap.getHeight() <= 256);
                    assertEquals(-9 + (piece % 3) * 66, pen);
                    assertEquals(-30 + 83 * (piece / 3), 13 - props.get("ascent").getAsInt());
                    int right = 0;
                    for (int y = 0; y < bitmap.getHeight(); y++)
                        for (int x = 0; x < width; x++)
                            if ((bitmap.getRGB(col * width + x, y) >>> 24) != 0)
                                right = Math.max(right, x + 1);
                    pen += Math.round((float) right * height / bitmap.getHeight()) + 1;
                    piece++;
                }
                assertEquals(7, piece);
                assertEquals(8, pen);
            }
        }
    }

    @Test
    void allStorageAndHotbarSlotsMatchTheSixRowChest() throws IOException {
        var inventory = image("port/inventory");
        var chest = image("chest_6");
        for (int row : new int[] {139, 157, 175, 197})
            for (int col = 0; col < 9; col++)
                for (int dx = 0; dx < 16; dx++)
                    for (int dy = 0; dy < 16; dy++) {
                        int x = 8 + 18 * col + dx;
                        assertEquals(
                                chest.getRGB(x, row + dy), inventory.getRGB(x + 9, row + dy - 136));
                    }
    }

    @Test
    void longNamesKeepTheirRankVisible() {
        String suffix = "선단 Lv.10  ·  부선장";
        String value = PortMenu.heading("가".repeat(50), suffix);
        assertTrue(value.endsWith(suffix));
        assertTrue(wiki.creeper.harbor.core.api.InventoryText.Face.COMPACT.width(value) <= 136);
        String name = "가".repeat(14);
        String complete = PortMenu.heading(name, suffix);
        assertEquals(name + "  ·  " + suffix, complete);
        var panel = PortMenu.panel(PortMenu.Frame.FLEET_MEMBER, complete, "");
        boolean found = false;
        for (var node :
                panel.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST)) {
            if (node instanceof TextComponent t && t.content().equals(complete)) {
                assertEquals(GlyphText.SMALL_FONT, t.font());
                found = true;
            }
        }
        assertTrue(found);
    }
}
