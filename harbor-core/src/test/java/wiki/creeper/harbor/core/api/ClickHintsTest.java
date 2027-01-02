package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class ClickHintsTest {
    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    @Test
    void trustedPromptsOnly() {
        Component msg =
                MiniMessage.miniMessage()
                        .deserialize(
                                ClickHints.template("<yellow>Shift+좌클릭 · 우클릭하세요. 좌·우클릭 <player>"),
                                Placeholder.unparsed("player", "좌클릭"));
        assertEquals("Shift+\ueba0 · \ueba1 우클릭하세요. \ueba0\ueba1 좌클릭", plain(msg));
        assertTrue(msg.toString().contains("harbor:mouse"));
        Component lore = ClickHints.decorate(Component.text("Shift + 우클릭 · 좌클릭하면"));
        assertEquals("Shift + \ueba1 · \ueba0 좌클릭하면", plain(lore));
        assertEquals(lore, ClickHints.decorate(lore));
    }

    @Test
    void preservesInflectionsAndShortLabels() {
        for (var ending :
                new String[] {
                    "으로", "해야", "해 봐", "해서", "하면", "해요", "하고", "한 뒤", "하세요", " 하여", " 해 주세요", " 한 뒤"
                }) {
            String raw = "주민에게 우클릭" + ending;
            String expected = "주민에게 \ueba1 우클릭" + ending;
            Component decorated = ClickHints.decorate(Component.text(raw));
            assertEquals(expected, plain(decorated));
            assertEquals(decorated, ClickHints.decorate(decorated));
            Component formatted = MiniMessage.miniMessage().deserialize(ClickHints.template(raw));
            assertEquals(expected, plain(ClickHints.decorate(formatted)));
        }
        assertEquals("\ueba0 · \ueba1", plain(ClickHints.decorate(Component.text("좌클릭 · 우클릭"))));
        assertEquals(
                "Shift+\ueba1 한 묶음", plain(ClickHints.decorate(Component.text("Shift+우클릭 한 묶음"))));
    }

    @Test
    void sheetMatchesGreenButton() throws Exception {
        String root = "/harbor-pack/assets/harbor/";
        var img = ImageIO.read(getClass().getResource(root + "textures/font/mouse.png"));
        try (var reader =
                new InputStreamReader(
                        getClass().getResourceAsStream(root + "font/mouse.json"),
                        StandardCharsets.UTF_8)) {
            var provider =
                    JsonParser.parseReader(reader)
                            .getAsJsonObject()
                            .getAsJsonArray("providers")
                            .get(0)
                            .getAsJsonObject();
            String row = provider.getAsJsonArray("chars").get(0).getAsString();
            assertEquals(2, row.length());
            assertEquals(28, img.getWidth());
            assertEquals(18, img.getHeight());
            assertEquals(9, provider.get("height").getAsInt());
            assertEquals(7, provider.get("ascent").getAsInt());
            int width = img.getWidth() / row.length();
            // Two source pixels per UI unit. The last row pads the 17-pixel silhouette.
            for (int x = 0; x < img.getWidth(); x++) {
                assertEquals(0, img.getRGB(x, img.getHeight() - 1) >>> 24);
            }
            for (String side : new String[] {"좌", "우"}) {
                char glyph = plain(ClickHints.decorate(Component.text(side + "클릭"))).charAt(0);
                assertTrue(row.indexOf(glyph) >= 0);
                int offset = row.indexOf(glyph) * width;
                int left = 0, right = 0;
                for (int x = 0; x < width; x++)
                    for (int y = 0; y < img.getHeight(); y++) {
                        int rgb = img.getRGB(offset + x, y);
                        if (rgb == 0xFF36B030 || rgb == 0xFF47D009 || rgb == 0xFF008542) {
                            if (x < width / 2) left++;
                            else right++;
                        }
                    }
                assertEquals(side.equals("좌") ? 21 : 0, left);
                assertEquals(side.equals("우") ? 21 : 0, right);
            }
        }
    }
}
