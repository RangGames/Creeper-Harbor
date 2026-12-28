package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class BitmapSizeTest {
    @Test
    void bitmapCellsFitBeforeDisplayScaling() throws Exception {
        var assets = Path.of("src/main/resources/harbor-pack/assets");
        int count = 0;
        try (var files = Files.walk(assets.resolve("harbor/font"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                var providers =
                        JsonParser.parseString(Files.readString(file))
                                .getAsJsonObject()
                                .getAsJsonArray("providers");
                for (var provider : providers) {
                    var p = provider.getAsJsonObject();
                    if (!p.get("type").getAsString().endsWith("bitmap")) continue;
                    String key = p.get("file").getAsString();
                    if (!key.startsWith("harbor:")) continue;
                    var image = assets.resolve("harbor/textures").resolve(key.substring(7));
                    // Some item icons come from the server overlay and are checked in the merged
                    // zip.
                    if (!Files.isRegularFile(image) && !key.startsWith("harbor:font/wardrobe_"))
                        continue;
                    var chars = p.getAsJsonArray("chars");
                    int columns = (int) chars.get(0).getAsString().codePoints().count();
                    try (var in = Files.newInputStream(image)) {
                        var header = ByteBuffer.wrap(in.readNBytes(24));
                        int width = header.getInt(16), height = header.getInt(20);
                        assertEquals(0, width % columns, key);
                        assertEquals(0, height % chars.size(), key);
                        assertTrue(width / columns <= 256 && height / chars.size() <= 256, key);
                        count++;
                    }
                }
            }
        }
        assertTrue(count > 0);
    }
}
