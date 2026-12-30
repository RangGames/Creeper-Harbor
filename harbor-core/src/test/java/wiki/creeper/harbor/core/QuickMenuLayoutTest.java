package wiki.creeper.harbor.core;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.core.api.GlyphText;

class QuickMenuLayoutTest {
    @Test
    void packedLabelsStayVisibleAndFitTheInkArea() throws Exception {
        var sprites =
                Path.of(
                        "../harbor-common/src/main/resources/harbor-pack/assets/harbor/textures/font");
        for (var dir : new String[] {"content", "island-content"}) {
            var menu = QuickMenu.load(Path.of("..", dir, QuickMenu.FILE), null).orElseThrow();
            for (var b : menu.buttons()) {
                var label = HarborCoreBootstrap.label(b).children();
                var background = label.getFirst().color();
                assertNotNull(background);
                assertNotEquals(0xffffff, background.value(), b.command());
                var text = label.get(1);
                assertTrue(28 + GlyphText.width(text) <= b.width() - 4, b.command());
                var ink = text.color();
                assertNotNull(ink);
                assertEquals(0xFFFFFE, ink.value(), b.command());
                assertEquals(b.label(), PlainTextComponentSerializer.plainText().serialize(text));
                assertNull(text.font(), b.command());
                assertEquals(ShadowColor.none(), label.getFirst().shadowColor(), b.command());
                assertEquals(ShadowColor.none(), text.shadowColor(), b.command());
                var png = ImageIO.read(sprites.resolve("quick_" + b.skin() + ".png").toFile());
                assertEquals(150, png.getWidth());
                // Compact buttons omit the middle 50 pixels of the 150-pixel sprite.
                // Preserve the white caption's contrast on the original four button faces.
                double minimum =
                        switch (b.skin()) {
                            case "green" -> 2.88;
                            case "blue" -> 3.07;
                            case "slate" -> 3.68;
                            case "beige" -> 3.64;
                            default -> throw new AssertionError(b.skin());
                        };
                for (int x = 28; x < 28 + GlyphText.width(text); x++) {
                    int sourceX = x < 50 ? x : x + 50;
                    var paper = TextColor.color(png.getRGB(sourceX, 10) & 0xffffff);
                    assertTrue(
                            (luminance(ink) + 0.05) / (luminance(paper) + 0.05) >= minimum,
                            b.command());
                }
            }
        }
    }

    @Test
    void fleetBannerKeepsTheCaptionAtTheSameInset() throws Exception {
        var assets = Path.of("../harbor-common/src/main/resources/harbor-pack/assets/harbor");
        var providers =
                JsonParser.parseString(Files.readString(assets.resolve("font/quick_menu.json")))
                        .getAsJsonObject()
                        .getAsJsonArray("providers");
        var banner =
                providers.asList().stream()
                        .map(p -> p.getAsJsonObject())
                        .filter(
                                p ->
                                        p.has("file")
                                                && p.get("file")
                                                        .getAsString()
                                                        .equals("harbor:font/quick_fleet.png"))
                        .findFirst()
                        .orElseThrow();
        String glyph = banner.getAsJsonArray("chars").get(0).getAsString();
        var image = ImageIO.read(assets.resolve("textures/font/quick_fleet.png").toFile());
        assertEquals(16, image.getWidth());
        assertEquals(banner.get("height").getAsInt(), image.getHeight());
        assertEquals(12, banner.get("ascent").getAsInt());
        int advance = 0;
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                if ((image.getRGB(x, y) >>> 24) != 0) advance = x + 2;
            }
        }
        var fleet = new QuickMenu.Button("선단", "", "선단", 100, Set.of(), "beige", "fleet");
        var art = HarborCoreBootstrap.label(fleet).children().getFirst();
        String picture = PlainTextComponentSerializer.plainText().serialize(art);
        assertTrue(picture.endsWith(glyph + GlyphText.space(28 - 6 - advance)));
    }

    @Test
    void compactLabelsKeepExplicitColorsAndOtherButtonsKeepTheirStyle() {
        var accent =
                new QuickMenu.Button("<aqua>도감</aqua>", "", "도감", 100, Set.of(), "beige", "book");
        var text = HarborCoreBootstrap.label(accent).children().get(1);
        assertEquals(TextColor.color(0x55FFFF), text.color());
        var wide = new QuickMenu.Button("도감", "", "도감", 150, Set.of(), "beige", "book");
        var original = HarborCoreBootstrap.label(wide).children().get(1);
        assertNull(original.color());
        assertNull(original.shadowColor());
        var plain = new QuickMenu.Button("도감", "", "도감", 100, Set.of(), "", "");
        assertEquals(original, HarborCoreBootstrap.label(plain));
    }

    private static double luminance(TextColor rgb) {
        return 0.2126 * linear(rgb.red())
                + 0.7152 * linear(rgb.green())
                + 0.0722 * linear(rgb.blue());
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
