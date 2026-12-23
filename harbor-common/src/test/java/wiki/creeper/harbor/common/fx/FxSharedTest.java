package wiki.creeper.harbor.common.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

/** Shared bus page: slot table mirrored in the shaders, layout, and the per viewer page state. */
class FxSharedTest {

    private static final Path SHADERS = Path.of("src/main/resources/harbor-pack/assets");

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
        Map<String, Integer> glsl =
                glslInts(SHADERS.resolve("harbor/shaders/include/fx_shared.glsl"));
        int checked = 0;
        for (Field f : FxShared.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String key = "SH_" + f.getName();
            assertTrue(glsl.containsKey(key), "fx_shared.glsl에 없음: " + key);
            assertEquals(f.getInt(null), glsl.get(key), key);
            checked++;
        }
        assertTrue(checked > 50, "checked " + checked);
    }

    @Test
    void textShaderUsesTheSharedOpacity() throws IOException {
        Map<String, Integer> vsh = glslInts(SHADERS.resolve("minecraft/shaders/core/text.vsh"));
        assertEquals(FxShared.OPACITY, vsh.get("HB_OPACITY_SHARED"));
    }

    @Test
    void layoutFitsTheBusRow() throws IOException {
        int width =
                glslInts(SHADERS.resolve("harbor/shaders/include/fx_bus.glsl")).get("BUS_WIDTH");
        assertTrue(FxShared.GLOBALS <= FxShared.FX_BASE);
        assertTrue(FxShared.FX_END <= FxShared.HUD_BASE);
        assertTrue(FxShared.SLOTS <= FxShared.STALE);
        assertTrue(FxShared.STALE < width);
        assertEquals(FxShared.AMB_BASE + FxShared.AMB_SIZE, FxShared.FISH_BASE);
        assertEquals(FxShared.FISH_BASE + FxShared.FISH_SIZE, FxShared.SEA_BASE);
        assertEquals(FxShared.SEA_BASE + FxShared.SEA_SIZE, FxShared.STORY_BASE);
        assertEquals(FxShared.STORY_BASE + FxShared.STORY_SIZE, FxShared.GLOBALS);
    }

    @Test
    void pageEncodesAgainstTheOrigin() {
        FxPage page = new FxPage();
        assertTrue(page.anchor(100.5, 64.2, -20.7));
        assertEquals(FxShared.MAGIC_VALUE, page.get(FxShared.MAGIC));
        page.setPos(FxShared.FISH_BASE, 101.5, 63.0, -20.0);
        assertEquals(FxShared.pos(1.5), page.get(FxShared.FISH_BASE));
        assertEquals(FxShared.pos(-1.0), page.get(FxShared.FISH_BASE + 1));
        assertEquals(FxShared.pos(1.0), page.get(FxShared.FISH_BASE + 2));
        // Close by: the origin stays
        assertFalse(page.anchor(300, 64, 100));
        // Far: re-anchored, the position is re-encoded
        int before = page.globalsVersion();
        assertTrue(page.anchor(1000, 64, -20));
        assertTrue(page.globalsVersion() != before);
        assertEquals(FxShared.pos(101.5 - 1000), page.get(FxShared.FISH_BASE));
    }

    @Test
    void revealReplacesBothMoveAndArrivalCoversEvenInTheSameTick() {
        FxPage page = new FxPage();
        page.anchor(0, 64, 0);
        int fade = FxShared.K_STORY_FIRST;
        page.effect(fade, 3, 0, 64, 0, 1, 60, 0, 72, 0x0B1C2A, 1000);
        page.effect(fade, 4, 0, 64, 0, 1, 0, 0, 90, 0xFFFFFF, 1001);
        page.effect(fade, 3, 0, 64, 0, 1, 60, 0, 61, 0x0B1C2A, 1012);
        page.effect(fade, 2, 0, 64, 0, 1, 0, 0, 16, 0x0B1C2A, 1012);
        assertEquals(2, page.effectCount());
        assertEquals(FxShared.kind(fade, 2), page.effects()[FxShared.FX_KIND]);
        assertFalse(page.expire(1027));
        assertTrue(page.expire(1028));
        assertEquals(1, page.effectCount());
        assertEquals(FxShared.kind(fade, 4), page.effects()[FxShared.FX_STRIDE + FxShared.FX_KIND]);
        assertTrue(page.expire(1091));
        assertFalse(page.active());
    }

    @Test
    void effectsExpireAndTheOldestMakesRoom() {
        FxPage page = new FxPage();
        page.anchor(0, 64, 0);
        assertFalse(page.active());
        for (int i = 0; i < FxShared.FX_MAX + 3; i++) {
            page.effect(FxShared.K_RIPPLE, 0, i, 63, 0, 2, 3, 0, 20, 0x88CCFF, 1000L + i);
        }
        assertEquals(FxShared.FX_MAX, page.effectCount());
        assertTrue(page.active());
        int[] fx = page.effects();
        assertEquals(FxShared.FX_STRIDE * FxShared.FX_MAX, fx.length);
        // The three oldest (x = 0, 1, 2) were replaced: no row holds x = 0
        for (int i = 0; i < FxShared.FX_MAX; i++) {
            assertTrue(fx[i * FxShared.FX_STRIDE + FxShared.FX_X] != FxShared.pos(0));
        }
        assertTrue(page.expire(1000L + FxShared.FX_MAX + 3 + 20));
        assertEquals(0, page.effectCount());
    }

    @Test
    void blocksAndHudSetDomainFlags() {
        FxPage page = new FxPage();
        page.anchor(0, 64, 0);
        page.set(FxShared.SEA_BASE, 3);
        page.set(FxShared.HUD_BASE + 2, 7);
        page.header(2, 62.9, 0, 65.6, 0);
        int flags = page.get(FxShared.FLAGS);
        assertEquals(2, flags & FxShared.F_INTENSITY_MASK);
        assertTrue((flags & FxShared.F_SEA) != 0);
        assertTrue((flags & FxShared.F_HUD) != 0);
        assertFalse((flags & FxShared.F_FISHING) != 0);
        int[] g = page.globals();
        assertEquals(FxPage.GLOBAL_SLOTS.length, g.length);
        assertEquals(7, g[FxShared.GLOBALS + 2]);
        page.clear(FxShared.SEA_BASE, FxShared.SEA_SIZE);
        page.header(2, 62.9, 0, 65.6, 0);
        assertFalse((page.get(FxShared.FLAGS) & FxShared.F_SEA) != 0);
    }

    @Test
    void optionsTravelWithTheHeader() {
        FxPage page = new FxPage();
        page.anchor(0, 64, 0);
        assertEquals(FxShared.O_ALL, page.get(FxShared.OPTIONS));
        int[] slots = FxPage.GLOBAL_SLOTS;
        assertEquals(FxShared.OPTIONS, slots[slots.length - 1]);
        page.header(2, 62.9, 0, 65.6, 0);
        int seq = page.get(FxShared.SEQ);
        int version = page.globalsVersion();
        page.options(FxShared.O_ALL & ~FxShared.O_BLOOM);
        assertTrue(page.globalsVersion() != version);
        page.header(2, 62.9, 0, 65.6, 0);
        assertEquals((seq + 1) & 0xFFFF, page.get(FxShared.SEQ));
        int[] g = page.globals();
        assertEquals(FxShared.O_ALL & ~FxShared.O_BLOOM, g[g.length - 1]);
        // Domain code cannot write it
        assertThrows(IllegalArgumentException.class, () -> page.set(FxShared.OPTIONS, 0));
    }

    @Test
    void optionBitsAreDistinctAndCoverAll() throws Exception {
        int all = 0;
        int count = 0;
        for (Field f : FxShared.class.getFields()) {
            if (f.getName().startsWith("O_") && !f.getName().equals("O_ALL")) {
                int bit = f.getInt(null);
                assertEquals(1, Integer.bitCount(bit), f.getName());
                assertEquals(0, all & bit, f.getName());
                all |= bit;
                count++;
            }
        }
        assertEquals(14, count);
        assertEquals(FxShared.O_ALL, all);
        // The shader reads the mask as a float varying: exact below 2^24
        assertTrue(FxShared.O_ALL < (1 << 24));
    }

    @Test
    void headerSlotsAreNotWritable() {
        FxPage page = new FxPage();
        assertThrows(IllegalArgumentException.class, () -> page.set(FxShared.FLAGS, 1));
        assertThrows(IllegalArgumentException.class, () -> page.set(FxShared.FX_BASE, 1));
        assertThrows(
                IllegalArgumentException.class, () -> page.setPos(FxShared.GLOBALS - 2, 0, 0, 0));
    }

    @Test
    void encoding() {
        assertEquals(0xFFE0, FxShared.pos(-1));
        assertEquals(0x7FFF, FxShared.pos(5000));
        assertEquals(0xF800, FxShared.rgb565(0xFF0000));
        assertEquals(0x2C5EA5, FxShared.glyph(0x2C, 0x5EA5));
        assertEquals(0x0302, FxShared.kind(2, 3));
        assertEquals(FxShared.FX_BASE + FxShared.FX_STRIDE, FxShared.fx(1));
    }

    @Test
    void clearEffectsDropsEveryRow() {
        FxPage page = new FxPage();
        page.anchor(0, 64, 0);
        page.effect(1, 0, 3, 64, 3, 1, 0, 0, 40, 0xFFFFFF, 1000);
        page.effect(1, 0, 5, 64, 5, 1, 0, 0, 40, 0xFFFFFF, 1000);
        int version = page.effectsVersion();
        page.clearEffects();
        assertEquals(0, page.effectCount());
        assertTrue(page.effectsVersion() != version);
    }
}
