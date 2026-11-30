package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
import wiki.creeper.harbor.common.fx.FxShared;

/** Sea event shader block: the layout mirrored in harbor:fx_sea.glsl and its encoding. */
class SeaFxLayoutTest {

    private static final Path SEA =
            Path.of(
                    "../harbor-common/src/main/resources/harbor-pack/assets/harbor/shaders/include/fx_sea.glsl");

    private static Map<String, Integer> glslInts(Path file) throws IOException {
        String src = Files.readString(file, StandardCharsets.UTF_8);
        Map<String, Integer> out = new HashMap<>();
        Matcher m = Pattern.compile("const int ([A-Z0-9_]+) = (-?\\d+);").matcher(src);
        while (m.find()) {
            out.put(m.group(1), Integer.parseInt(m.group(2)));
        }
        return out;
    }

    @Test
    void layoutMatchesTheShader() throws Exception {
        Map<String, Integer> glsl = glslInts(SEA);
        int checked = 0;
        for (Field f : SeaFxLayout.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String key = "SEA_" + f.getName();
            assertTrue(glsl.containsKey(key), "fx_sea.glsl에 없음: " + key);
            assertEquals(f.getInt(null), glsl.get(key), key);
            checked++;
        }
        assertTrue(checked >= 25, "checked " + checked);
    }

    @Test
    void slotsAndKindsStayInTheirRanges() throws Exception {
        for (Field f : SeaFxLayout.class.getFields()) {
            if (f.getName().startsWith("S_")) {
                int v = f.getInt(null);
                assertTrue(v >= 0 && v < FxShared.SEA_SIZE, f.getName());
            }
            if (f.getName().startsWith("K_")) {
                int v = f.getInt(null);
                assertTrue(v >= FxShared.K_SEA_FIRST && v <= FxShared.K_SEA_LAST, f.getName());
            }
        }
        // The kind word fits 16 bits
        int k = SeaFxLayout.kind(SeaFxLayout.T_SPECIAL, SeaFxLayout.P_END, 63, 15);
        assertTrue(k <= 0xFFFF);
        assertEquals(SeaFxLayout.T_SPECIAL, k & 15);
        assertEquals(SeaFxLayout.P_END, (k >> SeaFxLayout.PHASE_SHIFT) & 3);
        assertEquals(63, (k >> SeaFxLayout.DIR_SHIFT) & 63);
        assertEquals(15, (k >> SeaFxLayout.VARIANT_SHIFT) & 15);
        assertEquals(1, SeaFxLayout.kind(1, 0, -64, 0));
    }

    @Test
    void shipOrbitWrapsWithTheStampClock() {
        // Whole turns per 24000 ticks: the angle at stamp 0 and 24000 match (no jump at the wrap)
        double a0 = SeaFxLayout.shipAngle(0, 5, false);
        double a1 = SeaFxLayout.shipAngle(23999, 5, false);
        double step = Math.PI * 2 * SeaFxLayout.GHOST_TURNS / 24000.0;
        double diff = Math.IEEEremainder(a0 - a1, Math.PI * 2);
        assertEquals(step, diff, 1e-6);
    }
}
