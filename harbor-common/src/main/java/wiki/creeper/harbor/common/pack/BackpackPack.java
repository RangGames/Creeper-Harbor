package wiki.creeper.harbor.common.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/** Derive the wearer's underwater models from the pack's existing backpack assets. */
final class BackpackPack {
    private static final String ROOT = "assets/harbor/";
    private static final String DIR = "cosmetic/backpack/";

    private BackpackPack() {}

    static Map<String, byte[]> withVariants(PackSource source, Map<String, byte[]> generated)
            throws IOException {
        Map<String, byte[]> files = new HashMap<>(generated);
        var paths = source.paths();
        for (String name : List.of("creeper", "tackle", "turtle_shell")) {
            String key = DIR + name;
            String wet = key + "_underwater";
            String item = ROOT + "items/" + key + ".json";
            String texture = ROOT + "textures/item/" + key + ".png";
            if (!paths.contains(item)
                    || !paths.contains(texture)
                    || !paths.contains(ROOT + "models/item/" + key + ".json")) {
                continue;
            }
            // Inherit geometry and fixed transform. Keep the original tint sources.
            JsonObject original =
                    JsonParser.parseString(new String(source.read(item), StandardCharsets.UTF_8))
                            .getAsJsonObject();
            JsonObject model = original.getAsJsonObject("model");
            if (model.has("fallback")) {
                model = model.getAsJsonObject("fallback");
            }
            model.addProperty("model", "harbor:item/" + wet);
            original.add("model", model);
            files.put(
                    ROOT + "items/" + wet + ".json",
                    original.toString().getBytes(StandardCharsets.UTF_8));
            String parent =
                    """
                    {"parent":"harbor:item/%s","textures":{"0":{"sprite":"harbor:item/%s","force_translucent":true}}}
                    """
                            .formatted(key, wet);
            files.put(
                    ROOT + "models/item/" + wet + ".json", parent.getBytes(StandardCharsets.UTF_8));
            files.put(ROOT + "textures/item/" + wet + ".png", fade(source.read(texture)));
        }
        return files;
    }

    // Each opaque pixel becomes a pair of nearly identical alphas averaging 25% (proposed).
    // item.fsh recognizes the ordered pair for the extra near-camera fade. RGB stays intact.
    private static byte[] fade(byte[] png) throws IOException {
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
        if (src == null) throw new IOException("Invalid backpack texture");
        BufferedImage dst =
                new BufferedImage(
                        2 * src.getWidth(), 2 * src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < dst.getHeight(); y++) {
            for (int x = 0; x < dst.getWidth(); x++) {
                int argb = src.getRGB(x / 2, y / 2);
                int alpha = (argb >>> 24) * ((x & 1) == 0 ? 62 : 66) / 255;
                dst.setRGB(x, y, (alpha << 24) | (argb & 0xffffff));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(dst, "png", out);
        return out.toByteArray();
    }
}
