package wiki.creeper.harbor.common.pack;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * Boss shader files for the pack build (Harbor-Boss {@code BossFx}, proposed). The shaders live as
 * resources under {@code harbor-pack/} in this jar so they are versioned with the code that feeds
 * them:
 *
 * <ul>
 *   <li>{@code minecraft:shaders/core/text.vsh|fsh}: vanilla text shaders plus the bus decode
 *       (glyphs of text opacity 43 near the camera become pixels on the top screen edge)
 *   <li>{@code harbor:post_effect/boss_fx}: the post effect the server turns on for boss fight
 *       viewers (Player#postEffects)
 *   <li>{@code harbor:fx} font: one 1×1 glyph U+E000 the bus displays are written in
 * </ul>
 */
public final class BossFxPack {

    /** Resource folder in this jar; paths below it are pack paths. */
    static final String ROOT = "harbor-pack/";

    /** Pack files copied from the resources. */
    public static final List<String> FILES =
            List.of(
                    "assets/minecraft/shaders/core/text.vsh",
                    "assets/minecraft/shaders/core/text.fsh",
                    "assets/harbor/post_effect/boss_fx.json",
                    "assets/harbor/shaders/post/fx_cache.fsh",
                    "assets/harbor/shaders/post/fx_world.fsh",
                    "assets/harbor/shaders/post/fx_screen.fsh",
                    "assets/harbor/shaders/post/fx_bright.fsh",
                    "assets/harbor/shaders/include/fx_bus.glsl",
                    "assets/harbor/shaders/include/fx_common.glsl",
                    "assets/harbor/shaders/include/fx_volume.glsl");

    public static final String FONT_FILE = "assets/harbor/font/fx.json";
    public static final String TEXTURE_FILE = "assets/harbor/textures/font/fx_bus.png";

    private BossFxPack() {}

    /** All files, to add to the pack build's generated files. */
    public static Map<String, byte[]> files() {
        Map<String, byte[]> files = new TreeMap<>();
        for (String path : FILES) {
            files.put(path, resource(path));
        }
        files.put(
                FONT_FILE,
                ("{\"providers\":[{\"type\":\"bitmap\",\"file\":\"harbor:font/fx_bus.png\","
                                + "\"ascent\":1,\"height\":1,\"chars\":[\"\\ue000\"]}]}")
                        .getBytes(StandardCharsets.UTF_8));
        files.put(TEXTURE_FILE, texture());
        return files;
    }

    static byte[] resource(String path) {
        try (InputStream in = BossFxPack.class.getClassLoader().getResourceAsStream(ROOT + path)) {
            if (in == null) {
                throw new IllegalStateException("보스 셰이더 리소스가 없습니다: " + path);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 1×1 opaque white: the bus glyph (its color is the data, its size does not matter). */
    static byte[] texture() {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFFFFFFFF);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
