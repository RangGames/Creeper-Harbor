package wiki.creeper.harbor.common.pack;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * Shader files for the pack build (post effect {@code harbor:fx}: Harbor-Boss page and Core
 * FxService shared page, proposed). The files live as resources under {@code harbor-pack/} in this
 * jar so they are versioned with the code that feeds them; {@code harbor-pack/index.txt} lists them
 * (a test keeps it in sync with the folder):
 *
 * <ul>
 *   <li>{@code minecraft:shaders/core/text.vsh|fsh}: vanilla text shaders plus the bus decode
 *       (glyphs of text opacity 43/44 near the camera become pixels on the top screen edge)
 *   <li>{@code harbor:post_effect/fx}: the post effect the server turns on (Player#postEffects)
 *   <li>shader includes, post passes and effect textures ({@code textures/effect/*.png})
 *   <li>the menu skin: {@code harbor:ui/*} icon models and the container panels (generated from
 *       {@code models-src/ui})
 *   <li>{@code harbor:fx} font: one 1×1 glyph U+E000 the bus displays are written in (generated)
 * </ul>
 */
public final class FxPack {

    /** Resource folder in this jar; paths below it are pack paths. */
    static final String ROOT = "harbor-pack/";

    /** Pack files copied from the resources (from {@code harbor-pack/index.txt}). */
    public static final List<String> FILES = index();

    public static final String FONT_FILE = "assets/harbor/font/fx.json";
    public static final String TEXTURE_FILE = "assets/harbor/textures/font/fx_bus.png";

    private FxPack() {}

    private static List<String> index() {
        String text = new String(resource("index.txt"), StandardCharsets.UTF_8);
        List<String> out = new ArrayList<>();
        for (String line : text.lines().toList()) {
            String l = line.strip();
            if (!l.isEmpty() && !l.startsWith("#")) {
                out.add(l);
            }
        }
        return List.copyOf(out);
    }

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
        try (InputStream in = FxPack.class.getClassLoader().getResourceAsStream(ROOT + path)) {
            if (in == null) {
                throw new IllegalStateException("셰이더 리소스가 없습니다: " + path);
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
