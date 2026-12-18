package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

class AuctionPanelTest {
    private static final String ROOT = "/harbor-pack/assets/harbor/";

    private BufferedImage png(String name) throws IOException {
        return ImageIO.read(
                Objects.requireNonNull(
                        getClass().getResource(ROOT + "textures/font/" + name + ".png")));
    }

    @Test
    void matchesServerChestAndClickTargets() throws IOException {
        var chest = png("chest_6");
        var frame = png("auction/stall");
        var selected = png("auction/active");
        var numbers = png("auction/numbers");
        assertEquals(36, AuctionMenu.PAGE);
        JsonObject providers;
        try (var reader =
                new InputStreamReader(
                        Objects.requireNonNull(
                                getClass().getResourceAsStream(ROOT + "font/auction.json")),
                        StandardCharsets.UTF_8)) {
            providers = JsonParser.parseReader(reader).getAsJsonObject();
        }
        var fonts = providers.getAsJsonArray("providers");
        var spaces = fonts.get(0).getAsJsonObject().getAsJsonObject("advances");
        for (int tab = 0; tab < 7; tab++) {
            var text = (TextComponent) AuctionMenu.panel(tab, 10, 123);
            assertTrue(text.content().contains("11/123"));
            int pen = 8;
            for (char c : text.content().toCharArray()) {
                String key = String.valueOf(c);
                if (spaces.has(key)) {
                    pen += spaces.get(key).getAsInt();
                    continue;
                }
                int index = c == '\ue100' ? 1 : c == '\ue101' ? 2 : 3;
                var provider = fonts.get(index).getAsJsonObject();
                String chars = provider.getAsJsonArray("chars").get(0).getAsString();
                assertTrue(chars.contains(key));
                int top = 13 - provider.get("ascent").getAsInt();
                var bitmap = index == 1 ? frame : index == 2 ? selected : numbers;
                assertEquals(bitmap.getHeight(), provider.get("height").getAsInt());
                int width = bitmap.getWidth() / chars.length();
                if (index == 1) {
                    for (int row = 0; row < 10; row++) {
                        if (row == 0 || row == 5) continue;
                        int y = row < 6 ? 18 + 18 * row : row == 9 ? 197 : 139 + 18 * (row - 6);
                        for (int col = 0; col < 9; col++)
                            for (int dy = 0; dy < 16; dy++)
                                for (int dx = 0; dx < 16; dx++) {
                                    int x = 8 + 18 * col + dx;
                                    assertEquals(
                                            chest.getRGB(x, y + dy),
                                            frame.getRGB(x - pen, y + dy - top));
                                }
                    }
                } else if (index == 2) {
                    assertEquals(7 + tab * 18, pen);
                    assertEquals(18, top);
                    assertEquals(18, width);
                } else {
                    assertTrue(pen >= 98 && pen + width <= 132);
                    assertTrue(top >= 108 && top + bitmap.getHeight() <= 124);
                }
                int advance = 0;
                for (int x = 0; x < width; x++)
                    for (int y = 0; y < bitmap.getHeight(); y++)
                        if ((bitmap.getRGB(chars.indexOf(c) * width + x, y) >>> 24) != 0)
                            advance = x + 1;
                pen += advance + 1;
            }
            assertEquals(8, pen);
        }
    }
}
