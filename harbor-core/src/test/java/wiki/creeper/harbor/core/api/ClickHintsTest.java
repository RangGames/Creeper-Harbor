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
        assertEquals("Shift+\ueba0 · \ueba1 누르세요. \ueba0\ueba1 좌클릭", plain(msg));
        assertTrue(msg.toString().contains("harbor:mouse"));
        Component lore = ClickHints.decorate(Component.text("Shift + 우클릭 · 좌클릭하면"));
        assertEquals("Shift + \ueba1 · \ueba0 누르면", plain(lore));
        assertEquals(lore, ClickHints.decorate(lore));
    }

    @Test
    void sheetMatchesGreenButton() throws Exception {
        String root = "/harbor-pack/assets/harbor/";
        var img = ImageIO.read(getClass().getResource(root + "textures/font/mouse.png"));
        try (var reader =
                new InputStreamReader(
                        getClass().getResourceAsStream(root + "font/mouse.json"),
                        StandardCharsets.UTF_8)) {
            String row =
                    JsonParser.parseReader(reader)
                            .getAsJsonObject()
                            .getAsJsonArray("providers")
                            .get(0)
                            .getAsJsonObject()
                            .getAsJsonArray("chars")
                            .get(0)
                            .getAsString();
            for (String side : new String[] {"좌", "우"}) {
                char glyph = plain(ClickHints.decorate(Component.text(side + "클릭"))).charAt(0);
                int offset = row.indexOf(glyph) * 12;
                int left = 0, right = 0;
                for (int x = 0; x < 12; x++)
                    for (int y = 2; y <= 7; y++) {
                        int rgb = img.getRGB(offset + x, y);
                        if (((rgb >> 8) & 255) - (rgb & 255) > 100) {
                            if (x < 6) left++;
                            else right++;
                        }
                    }
                assertEquals(side.equals("좌"), left > 0);
                assertEquals(side.equals("우"), right > 0);
            }
        }
    }
}
