package wiki.creeper.harbor.world.env;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;
import wiki.creeper.harbor.world.content.AmbienceDef;
import wiki.creeper.harbor.world.content.AmbienceShader;
import wiki.creeper.harbor.world.content.AmbienceShader.Param;

/** Ambience shader block: slot table shared with fx_ambience.glsl, look math and parsing. */
class AmbienceFxTest {

    private static final Path INCLUDE =
            Path.of(
                    "../harbor-common/src/main/resources/harbor-pack/assets/harbor/shaders/include/fx_ambience.glsl");

    private static Map<String, Integer> glslInts() throws IOException {
        String src = Files.readString(INCLUDE, StandardCharsets.UTF_8);
        Map<String, Integer> out = new HashMap<>();
        Matcher m = Pattern.compile("const int ([A-Z0-9_]+) = (-?\\d+);").matcher(src);
        while (m.find()) {
            out.put(m.group(1), Integer.parseInt(m.group(2)));
        }
        return out;
    }

    @Test
    void slotsMatchTheShader() throws Exception {
        Map<String, Integer> glsl = glslInts();
        int checked = 0;
        for (Field f : AmbienceSlots.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String key = "AMB_" + f.getName();
            assertTrue(glsl.containsKey(key), "fx_ambience.glsl에 없음: " + key);
            assertEquals(f.getInt(null), glsl.get(key), key);
            checked++;
        }
        assertEquals(11, checked);
        assertEquals(FxShared.AMB_SIZE, AmbienceSlots.SIZE);
        for (AmbienceShader.Style s : AmbienceShader.Style.values()) {
            String key = "AMB_S_" + s.name();
            assertEquals(s.id(), glsl.get(key), key);
            assertTrue(s.id() > 0 && s.id() < 16, "4 bits: " + s);
        }
    }

    @Test
    void encodesTheBlock() {
        double[] v = AmbienceLook.fallback();
        int[] out = AmbienceLook.encode(v, 3, 1, 1.0, -1);
        assertEquals(3 | (1 << 4) | (255 << 8), out[AmbienceSlots.STYLE]);
        assertEquals(23999, out[AmbienceSlots.DAY]);
        assertEquals(FxShared.rgb565(0xFFFFFF), out[AmbienceSlots.SKY]);
        assertEquals(FxShared.rgb565(0x3A7FB0), out[AmbienceSlots.WATER]);
        // fog_height 0.5 → nibble 8 (rounded), no density, no shafts
        assertEquals(8 << 4, out[AmbienceSlots.FOG_PARAMS]);
        assertEquals(0, out[AmbienceSlots.LOOK]);
        assertEquals(0, out[AmbienceSlots.PHASE]);
    }

    @Test
    void resolvesPhasesAndEases() {
        AmbienceDef def =
                parse(
                        """
                        id: region/harbor
                        shader:
                          style: harbor
                          sky_blend: 0.8
                          fog_density: 0.2
                          water_color: "#000000"
                          particles: 0.3
                        phases:
                          - id: night
                            time: [13000, 23000]
                            fade: 1000
                            shader: {glow: 1.0, water_color: "#ffffff"}
                        """);
        AmbienceShader sh = def.shader();
        assertNotNull(sh);
        assertEquals(AmbienceShader.Style.HARBOR, sh.style());
        assertEquals(0.3, sh.particleScale(), 1e-9);
        double[] noon = AmbienceLook.resolve(def, 6000);
        assertEquals(0.8, AmbienceLook.get(noon, Param.SKY_BLEND), 1e-9);
        assertEquals(0, AmbienceLook.get(noon, Param.GLOW), 1e-9);
        double[] midnight = AmbienceLook.resolve(def, 18000);
        assertEquals(1.0, AmbienceLook.get(midnight, Param.GLOW), 1e-9);
        double[] dusk = AmbienceLook.resolve(def, 13500);
        double g = AmbienceLook.get(dusk, Param.GLOW);
        assertTrue(g > 0 && g < 1, "half way into the fade: " + g);

        double[] shown = AmbienceLook.hidden(noon);
        assertEquals(0, AmbienceLook.get(shown, Param.SKY_BLEND), 1e-9);
        double k = AmbienceLook.rate(60);
        boolean moving = true;
        int ticks = 0;
        while (moving && ticks < 1000) {
            moving = AmbienceLook.step(shown, noon, k);
            ticks++;
        }
        assertFalse(moving);
        assertTrue(ticks > 40 && ticks < 200, "ticks " + ticks);
        assertEquals(0.8, AmbienceLook.get(shown, Param.SKY_BLEND), 1e-9);
    }

    @Test
    void rejectsBadValues() {
        ValidationErrors errors = new ValidationErrors();
        YamlNode node =
                YamlNode.parse(
                                "t.yml",
                                new StringReader(
                                        "id: region/harbor\nshader: {style: neon, fog_density: 2,"
                                                + " sky_tint: red}\n"),
                                errors)
                        .orElseThrow();
        AmbienceDef.TYPE.parser().parse(node, new ParseContext());
        assertEquals(3, errors.size(), errors.toString());
    }

    private static AmbienceDef parse(String yaml) {
        ValidationErrors errors = new ValidationErrors();
        YamlNode node = YamlNode.parse("t.yml", new StringReader(yaml), errors).orElseThrow();
        AmbienceDef def = AmbienceDef.TYPE.parser().parse(node, new ParseContext());
        assertTrue(errors.isEmpty(), errors.toString());
        return def;
    }
}
