package wiki.creeper.harbor.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.format.TextColor;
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
                assertTrue(
                        Math.max(ink.red(), Math.max(ink.green(), ink.blue())) > 63, b.command());
                var png = ImageIO.read(sprites.resolve("quick_" + b.skin() + ".png").toFile());
                assertEquals(150, png.getWidth());
                var paper = TextColor.color(png.getRGB(72, 10) & 0xffffff);
                assertTrue((luminance(paper) + 0.05) / (luminance(ink) + 0.05) >= 4.5, b.command());
            }
        }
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
