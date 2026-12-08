package wiki.creeper.harbor.common.pack;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Keeps NPCs lit at night (proposed). Pixel (0, 0) of every {@code
 * assets/<ns>/textures/entity/npc/*.png} becomes RGB 72, 66, {@link #LIGHT} with full alpha; that
 * corner is unused by the skin layout. The core entity vertex shader gets a hook that raises the
 * block light of a marked texture to at least {@link #LIGHT}, so players and mobs are left alone.
 *
 * <p>The hook is patched into whichever {@code entity.vsh} the pack ends up with: a merged pack's
 * own (e.g. ModelEngine's, whose {@code entity.fsh} needs its vertex shader's outputs) wins over
 * Harbor's vanilla copy, so other packs' entity shaders keep working.
 */
final class NpcSkinMarker {

    /** Minimum block light of an NPC (0..15, proposed value). */
    static final int LIGHT = 15;

    static final int ARGB = 0xFF000000 | 72 << 16 | 66 << 8 | LIGHT;

    static final String SHADER = "assets/minecraft/shaders/core/entity.vsh";

    private static final Pattern NPC_SKIN =
            Pattern.compile("assets/[a-z0-9_.-]+/textures/entity/npc/[a-z0-9_./-]+\\.png");
    private static final Pattern SAMPLER0 =
            Pattern.compile("(?m)^[ \\t]*uniform\\s+sampler2D\\s+Sampler0\\s*;[ \\t]*\\R?");
    private static final String MAIN = "void main()";
    private static final String CALL = "sample_lightmap(Sampler2, UV2)";
    private static final String HOOK = "harbor_npc_light";
    private static final String BLOCK =
            """
            // Harbor: NPC skins carry RGB 72, 66, <light> in pixel (0, 0) (Common NpcSkinMarker);
            // a marked texture is lit with at least <light> block light.
            uniform sampler2D Sampler0;

            #if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
            ivec2 harbor_npc_light(ivec2 uv2) {
                ivec4 marker = ivec4(round(texelFetch(Sampler0, ivec2(0), 0) * 255.0));
                if (marker.r == 72 && marker.g == 66 && marker.a == 255 && marker.b <= 15) {
                    uv2.x = max(uv2.x, marker.b * 16);
                }
                return uv2;
            }
            #endif

            """;

    private NpcSkinMarker() {}

    /** Whether a merged pack's copy of this path should win over Harbor's generated one. */
    static boolean yieldsToPacks(String path) {
        return path.equals(SHADER);
    }

    /** The file with the marker or shader hook added if it is one of ours, otherwise data. */
    static byte[] apply(String path, byte[] data, List<String> notes) {
        if (path.equals(SHADER)) {
            return patchShader(data, notes);
        }
        if (!NPC_SKIN.matcher(path).matches()) {
            return data;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
            if (image == null || image.getRGB(0, 0) == ARGB) {
                return data;
            }
            BufferedImage out =
                    new BufferedImage(
                            image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            out.getGraphics().drawImage(image, 0, 0, null);
            out.setRGB(0, 0, ARGB);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            return data;
        }
    }

    static byte[] patchShader(byte[] data, List<String> notes) {
        String src = new String(data, StandardCharsets.UTF_8);
        if (src.contains(HOOK)) {
            return data;
        }
        int main = src.indexOf(MAIN);
        if (main < 0 || !src.contains(CALL)) {
            notes.add(SHADER + ": 조명 호출을 찾지 못해 NPC 밤 밝기를 넣지 않았습니다");
            return data;
        }
        // Declare Sampler0 once, unconditionally, ahead of the hook (packs may declare it under
        // their own #ifdef)
        String head = SAMPLER0.matcher(src.substring(0, main)).replaceAll("");
        String body =
                src.substring(main).replace(CALL, "sample_lightmap(Sampler2, " + HOOK + "(UV2))");
        return (head + BLOCK + body).getBytes(StandardCharsets.UTF_8);
    }
}
