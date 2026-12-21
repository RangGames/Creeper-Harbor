package wiki.creeper.harbor.shop.cosmetic;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import javax.imageio.ImageIO;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.season.content.TitleDef;
import wiki.creeper.harbor.shop.content.CosmeticDef;

class TitleFramesTest {
    private static final Path PACK = Path.of("../harbor-common/src/main/resources/harbor-pack");

    @Test
    void everyTitleAndFrameHasOneIndexedBitmap() throws Exception {
        var loader = new ContentLoader();
        loader.register(TitleDef.TYPE);
        loader.register(CosmeticDef.TYPE);
        var data = loader.load(Path.of("../content")).orThrow();
        var titles =
                data.all(TitleDef.TYPE).values().stream().map(TitleDef::name).distinct().toList();
        var frames =
                data.all(CosmeticDef.TYPE).values().stream()
                        .filter(c -> c.category() == CosmeticDef.Category.TITLE_FRAME)
                        .toList();
        assertFalse(titles.isEmpty());
        assertFalse(frames.isEmpty());
        Set<String> expected = new HashSet<>();
        Set<String> twoTone = new HashSet<>();
        for (var frame : frames)
            for (var title : titles) {
                var badge =
                        assertInstanceOf(
                                TextComponent.class,
                                TitleFrames.badge(frame.id().path(), title),
                                frame.id() + " " + title);
                assertEquals(Key.key("harbor:title_frames"), badge.font());
                assertEquals(1, badge.content().length());
                assertTrue(expected.add(badge.content()), "Reused glyph: " + title);
                if (title.startsWith("<aqua>") && title.contains("<gold>"))
                    twoTone.add(badge.content());
            }

        var index = Files.readAllLines(PACK.resolve("index.txt"));
        String font = "assets/harbor/font/title_frames.json";
        assertTrue(index.contains(font));
        var providers =
                JsonParser.parseString(Files.readString(PACK.resolve(font)))
                        .getAsJsonObject()
                        .getAsJsonArray("providers");
        Set<String> actual = new HashSet<>();
        for (var provider : providers) {
            var p = provider.getAsJsonObject();
            String path = p.get("file").getAsString().replace("harbor:", "assets/harbor/textures/");
            assertTrue(index.contains(path), path);
            var image = ImageIO.read(PACK.resolve(path).toFile());
            var rows = p.getAsJsonArray("chars");
            assertEquals(0, image.getHeight() % rows.size());
            int height = image.getHeight() / rows.size();
            assertTrue(height == 18 || height == 36);
            for (int row = 0; row < rows.size(); row++) {
                var glyph = rows.get(row).getAsString();
                assertTrue(actual.add(glyph), path);
                if (twoTone.contains(glyph)) {
                    var pixels =
                            image.getRGB(
                                    0,
                                    row * height,
                                    image.getWidth(),
                                    height,
                                    null,
                                    0,
                                    image.getWidth());
                    assertTrue(
                            java.util.Arrays.stream(pixels).anyMatch(v -> v == 0xff55ffff),
                            path + " missing aqua");
                    assertTrue(
                            java.util.Arrays.stream(pixels).anyMatch(v -> v == 0xffffb446),
                            path + " missing gold");
                }
                assertTrue(
                        (image.getRGB(image.getWidth() / 4, row * height + height / 2) >>> 24) > 0,
                        path + " row " + row);
            }
        }
        assertEquals(expected, actual);
    }

    @Test
    void unknownLabelsStillUseTheChatFallback() {
        assertNull(TitleFrames.badge("cosmetic/frame_deep", "unknown"));
        assertNull(TitleFrames.badge("cosmetic/other", TitleFrames.sample()));
    }
}
