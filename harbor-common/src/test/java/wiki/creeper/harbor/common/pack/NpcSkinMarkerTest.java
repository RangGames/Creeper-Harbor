package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class NpcSkinMarkerTest {

    private static final String SKIN = "assets/harbor/textures/entity/npc/hansol.png";

    private static byte[] skin() throws IOException {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(8, 8, 0xFF112233);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    @Test
    void stampsNpcSkins() throws IOException {
        List<String> notes = new ArrayList<>();
        byte[] out = NpcSkinMarker.apply(SKIN, skin(), notes);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(out));
        assertEquals(NpcSkinMarker.ARGB, image.getRGB(0, 0));
        assertEquals(0xFF112233, image.getRGB(8, 8));
        assertSame(out, NpcSkinMarker.apply(SKIN, out, notes));
        assertTrue(notes.isEmpty());
    }

    @Test
    void leavesOtherTexturesAlone() throws IOException {
        byte[] data = skin();
        assertSame(
                data,
                NpcSkinMarker.apply(
                        "assets/harbor/textures/entity/fish/cod.png", data, new ArrayList<>()));
    }

    @Test
    void patchesHarborsEntityShader() {
        Map<String, byte[]> files = FxPack.files();
        String out = patch(files.get(NpcSkinMarker.SHADER));
        assertTrue(out.contains("sample_lightmap(Sampler2, harbor_npc_light(UV2))"), out);
        assertEquals(1, count(out, "uniform sampler2D Sampler0;"));
    }

    @Test
    void patchesAnotherPacksShaderKeepingItsOutputs() {
        String other =
                """
                #ifdef MAYBE_PLAYERDISP
                uniform sampler2D Sampler0;
                #endif
                uniform sampler2D Sampler2;
                layout(location = 8) out vec2 texCoord1;
                void main() {
                    lightMapColor = sample_lightmap(Sampler2, UV2);
                    texCoord1 = vec2(0.0);
                }
                """;
        String out = patch(other.getBytes(StandardCharsets.UTF_8));
        assertEquals(1, count(out, "uniform sampler2D Sampler0;"));
        assertTrue(out.contains("texCoord1 = vec2(0.0);"));
        assertTrue(out.contains("harbor_npc_light(UV2)"));
        assertEquals(out, patch(out.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void notesShadersWithoutTheLightmapCall() {
        List<String> notes = new ArrayList<>();
        byte[] data = "void main() {}".getBytes(StandardCharsets.UTF_8);
        assertSame(data, NpcSkinMarker.apply(NpcSkinMarker.SHADER, data, notes));
        assertEquals(1, notes.size());
    }

    @Test
    void patchesOnlyTheCompatiblePlayerDisplayFragmentOnce() {
        var notes = new ArrayList<String>();
        byte[] other = "void main() {}".getBytes(StandardCharsets.UTF_8);
        assertSame(other, NpcSkinMarker.apply(NpcSkinMarker.FRAGMENT, other, notes));
        byte[] legacy = "#define MAYBE_PLAYERDISP 1".getBytes(StandardCharsets.UTF_8);
        assertSame(legacy, NpcSkinMarker.apply(NpcSkinMarker.FRAGMENT, legacy, notes));
        assertEquals(1, notes.size());
        byte[] merged =
                """
                #define MAYBE_PLAYERDISP 1
                void main() {
                executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
                fragColor = sampleColorForAccumulation(texture(Sampler0, texCoord0) * lightMapColor);
                }
                """
                        .getBytes(StandardCharsets.UTF_8);
        byte[] patched = NpcSkinMarker.apply(NpcSkinMarker.FRAGMENT, merged, notes);
        String shader = new String(patched, StandardCharsets.UTF_8);
        assertTrue(shader.contains("ivec4(72, 66, " + NpcSkinMarker.LIGHT + ", 255)"));
        assertTrue(shader.contains("npcTint.a * ColorModulator.a > 0.16"));
        assertTrue(shader.contains("if (skin.a < 0.5) discard;"));
        assertTrue(shader.contains("executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);"));
        assertTrue(shader.contains("sampleColorForAccumulation(npc)"));
        assertTrue(
                shader.stripTrailing()
                        .endsWith(
                                "fragColor = sampleColorForAccumulation(texture(Sampler0, texCoord0) * lightMapColor);\n}"));
        assertSame(patched, NpcSkinMarker.apply(NpcSkinMarker.FRAGMENT, patched, notes));
        assertEquals(1, notes.size());
    }

    private static String patch(byte[] data) {
        List<String> notes = new ArrayList<>();
        String out =
                new String(
                        NpcSkinMarker.apply(NpcSkinMarker.SHADER, data, notes),
                        StandardCharsets.UTF_8);
        assertTrue(notes.isEmpty(), notes.toString());
        return out;
    }

    private static int count(String s, String part) {
        int n = 0;
        for (int i = s.indexOf(part); i >= 0; i = s.indexOf(part, i + 1)) {
            n++;
        }
        return n;
    }
}
