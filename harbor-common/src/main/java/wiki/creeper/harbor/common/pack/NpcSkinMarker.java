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
 * Keeps NPCs lit at night and protects the colors and coverage of marked skins. Pixel (0, 0) of
 * every {@code assets/<ns>/textures/entity/npc/*.png} becomes RGB 72, 66, {@link #LIGHT} with full
 * alpha; that corner is unused by the skin layout. The core entity vertex shader gets a hook that
 * raises the block light of a marked texture to at least {@link #LIGHT}, so players and mobs are
 * left alone.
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

    static final String FRAGMENT = "assets/minecraft/shaders/core/entity.fsh";

    private static final Pattern NPC_SKIN =
            Pattern.compile("assets/[a-z0-9_.-]+/textures/entity/npc/[a-z0-9_./-]+\\.png");
    private static final Pattern SAMPLER0 =
            Pattern.compile("(?m)^[ \\t]*uniform\\s+sampler2D\\s+Sampler0\\s*;[ \\t]*\\R?");
    private static final String MAIN = "void main()";
    private static final String CALL = "sample_lightmap(Sampler2, UV2)";
    private static final String HOOK = "harbor_npc_light";
    // Some client uploads start an RGBA texture up to three bytes before the skin data. The
    // original four-byte signature still spans the first two texels. Only accept the whole tag,
    // never a skin colour or an alpha value alone. Use the same offset for light and coverage.
    private static final String OFFSET =
            """
            int harbor_npc_offset() {
                if (textureSize(Sampler0, 0) != ivec2(64)) return -1;
                ivec4 first = ivec4(round(texelFetch(Sampler0, ivec2(0), 0) * 255.0));
                const ivec4 marker = ivec4(72, 66, %d, 255);
                if (first == marker) return 0;
                if (first.g != 72 && first.b != 72 && first.a != 72) return -1;
                ivec4 second = ivec4(round(texelFetch(Sampler0, ivec2(1, 0), 0) * 255.0));
                if (ivec4(first.gba, second.r) == marker) return 1;
                if (ivec4(first.ba, second.rg) == marker) return 2;
                if (ivec4(first.a, second.rgb) == marker) return 3;
                return -1;
            }

            """
                    .formatted(LIGHT);

    private static final String PIXEL =
            """
            vec4 harbor_npc_pixel(ivec2 at, int shift) {
                vec4 current = texelFetch(Sampler0, at, 0);
                if (shift == 0) return current;
                // A displaced pixel can straddle rows. The last texel is transparent padding.
                ivec2 adjacent = at.x == 63 ? ivec2(0, at.y + 1) : at + ivec2(1, 0);
                vec4 following = adjacent.y < 64 ? texelFetch(Sampler0, adjacent, 0) : vec4(0.0);
                if (shift == 1) return vec4(current.gba, following.r);
                if (shift == 2) return vec4(current.ba, following.rg);
                return vec4(current.a, following.rgb);
            }

            """;

    private static final String BLOCK =
            """
            // Harbor: NPC skins carry RGB 72, 66, <light> in pixel (0, 0) (Common NpcSkinMarker);
            // a marked texture is lit with at least <light> block light.
            uniform sampler2D Sampler0;

            #if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
            """
                    + OFFSET
                    + """
            ivec2 harbor_npc_light(ivec2 uv2) {
                if (harbor_npc_offset() >= 0) {
                    uv2.x = max(uv2.x, %d * 16);
                }
                return uv2;
            }
            #endif

            """
                            .formatted(LIGHT);

    // Read marked mannequin skins identically in all three transparency passes. Transparent
    // sleeve/hat texels must not write depth or absorb light. Solid texels keep their original
    // pigment, with neutral shading independent of overlay tint and light-map alpha. Keep
    // intentional invisibility intact.
    private static final String COVERAGE =
            """
                #if !defined(EMISSIVE) && !defined(GLINT) && !defined(DISSOLVE) && !defined(OIT_ADDITIVE) && !defined(APPLY_TEXTURE_MATRIX)
                int npcShift = harbor_npc_offset();
                if (npcShift >= 0) {
                    #ifdef PER_FACE_LIGHTING
                    vec4 npcTint = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
                    #else
                    vec4 npcTint = vertexColor;
                    #endif
                    // Keep the invisible-entity pass (alpha 0.15) and fully hidden actors intact.
                    // Partial tint must not send a visible actor through the player display shader.
                    if (npcTint.a * ColorModulator.a > 0.16) {
                        ivec2 at = clamp(ivec2(texCoord0 * 64.0), ivec2(0), ivec2(63));
                        vec4 skin = harbor_npc_pixel(at, npcShift);
                        if (skin.a < 0.5) discard;
                        #ifdef OIT_ALPHA_ONLY
                        executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);
                        #else
                        vec3 light = npcTint.rgb * ColorModulator.rgb * lightMapColor.rgb;
                        float shade = clamp(max(light.r, max(light.g, light.b)), 0.0, 1.0);
                        vec3 lit = skin.rgb * shade;
                        vec4 npc = apply_fog(vec4(lit, 1.0), sphericalVertexDistance, cylindricalVertexDistance,
                                             FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart,
                                             FogRenderDistanceEnd, FogColor);
                        #ifdef OIT_ACCUMULATE
                        npc = sampleColorForAccumulation(npc);
                        #endif
                        fragColor = npc;
                        #endif
                        return;
                    }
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
        if (path.equals(FRAGMENT)) {
            String src = new String(data, StandardCharsets.UTF_8);
            // Only the merged player-display shader for this client generation has this contract.
            if (!src.contains("MAYBE_PLAYERDISP") || src.contains("vec4 npcTint")) return data;
            String start = MAIN + " {";
            if (!src.contains(start)
                    || !src.contains("executeAlphaOnlyPhase(")
                    || !src.contains("sampleColorForAccumulation(")
                    || !src.contains("texCoord0")
                    || !src.contains("lightMapColor")) {
                notes.add(FRAGMENT + ": NPC 스킨을 처리할 수 없는 셰이더 버전입니다");
                return data;
            }
            return src.replace(start, OFFSET + PIXEL + start + "\n" + COVERAGE)
                    .getBytes(StandardCharsets.UTF_8);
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
