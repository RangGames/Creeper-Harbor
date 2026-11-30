package wiki.creeper.harbor.boss.logic;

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

/** Boss shader bus encoding, and the slot table shared with the pack shaders. */
class FxBusTest {

    private static final Path SHADERS =
            Path.of("../harbor-common/src/main/resources/harbor-pack/assets");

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
    void slotTableMatchesTheShader() throws Exception {
        Map<String, Integer> glsl = glslInts(SHADERS.resolve("harbor/shaders/include/fx_bus.glsl"));
        int checked = 0;
        for (Field f : FxBus.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String name = f.getName();
            if (name.equals("OPACITY") || name.equals("SLOTS") || name.equals("GLOBALS")) {
                continue;
            }
            String key = glsl.containsKey(name) ? name : "SL_" + name;
            if (name.equals("UNIT")) {
                continue;
            }
            assertTrue(glsl.containsKey(key), "fx_bus.glsl에 없음: " + name);
            assertEquals(f.getInt(null), glsl.get(key), name);
            checked++;
        }
        assertTrue(checked > 60, "checked " + checked);
        // The stale counter lives past the slots, inside the bus target
        assertTrue(glsl.get("SL_STALE") >= FxBus.SLOTS);
        assertTrue(glsl.get("SL_STALE") < glsl.get("BUS_WIDTH"));
    }

    @Test
    void textShaderUsesTheSameMarker() throws IOException {
        Map<String, Integer> vsh = glslInts(SHADERS.resolve("minecraft/shaders/core/text.vsh"));
        assertEquals(FxBus.OPACITY, vsh.get("HB_OPACITY"));
        assertEquals(FxBus.EXPORT_BASE, vsh.get("HB_EXPORT"));
        assertEquals(FxBus.SLOTS, vsh.get("HB_EXPORT_END"));
    }

    @Test
    void encoding() {
        assertEquals(0xFFE0, FxBus.pos(-1));
        assertEquals(32, FxBus.pos(1));
        assertEquals(0x7FFF, FxBus.pos(5000));
        assertEquals(0, FxBus.len(-3));
        assertEquals(0xFFFF, FxBus.ratio(2));
        assertEquals(0, FxBus.angle(0));
        assertEquals(16384, FxBus.angle(Math.PI / 2));
        assertEquals(0, FxBus.angle(Math.PI * 2));
        assertEquals(0xF800, FxBus.rgb565(0xFF0000));
        assertEquals(0x07E0, FxBus.rgb565(0x00FF00));
        assertEquals(0x001F, FxBus.rgb565(0x0000FF));
        assertEquals(23999, FxBus.stamp(-1));
        assertEquals(0x07B0F5, FxBus.glyph(7, 0xB0F5));
        FxBus bus = new FxBus();
        assertEquals(FxBus.MAGIC_VALUE, bus.get(FxBus.MAGIC));
        assertEquals(FxBus.NEVER, bus.get(FxBus.ST_HIT));
        bus.setInt(FxBus.ORIGIN_X, -900);
        int hi = bus.get(FxBus.ORIGIN_X);
        int lo = bus.get(FxBus.ORIGIN_X + 1);
        assertEquals(-900, (hi << 16) | lo);
        assertEquals(FxBus.FX_BASE + 3 * FxBus.FX_STRIDE, FxBus.fx(3));
        assertTrue(FxBus.fx(FxBus.FX_MAX - 1) + FxBus.FX_STRIDE <= FxBus.EXPORT_BASE);
    }
}
