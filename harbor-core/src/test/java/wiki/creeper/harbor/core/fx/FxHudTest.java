package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import wiki.creeper.harbor.core.api.FxHud;

/** HUD conventions shared with the pack's fx_hud.glsl, and the damage trail. */
class FxHudTest {

    private static final Path HUD =
            Path.of(
                    "../harbor-common/src/main/resources/harbor-pack/assets/harbor/shaders/include/fx_hud.glsl");

    @Test
    void constantsMatchTheShader() throws IOException, IllegalAccessException {
        String src = Files.readString(HUD, StandardCharsets.UTF_8);
        Map<String, Integer> glsl = new HashMap<>();
        Matcher m = Pattern.compile("const int (HUD_[A-Z0-9_]+) = (-?\\d+);").matcher(src);
        while (m.find()) {
            glsl.put(m.group(1), Integer.parseInt(m.group(2)));
        }
        int checked = 0;
        for (Field f : FxHud.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String key = "HUD_" + f.getName();
            assertTrue(glsl.containsKey(key), "fx_hud.glsl에 없음: " + key);
            assertEquals(f.getInt(null), glsl.get(key), key);
            checked++;
        }
        assertTrue(checked >= 20, "checked " + checked);
    }

    @Test
    void extraSlotsAreInTheFreeRange() {
        for (int s :
                new int[] {
                    FxHud.H_BOSS_TIME,
                    FxHud.H_BOSS_MARK,
                    FxHud.H_BOSS_TUG,
                    FxHud.H_COMBO_WINDOW,
                    FxHud.H_COMBO_DAMAGE,
                    FxHud.H_COMBO_RANK_AT
                }) {
            assertTrue(s >= FxShared.H_FREE && s < FxShared.HUD_SIZE, "slot " + s);
        }
        assertEquals(FxShared.HUD_BASE + FxShared.H_BOSS_HP, FxHud.slot(FxShared.H_BOSS_HP));
    }

    @Test
    void packing() {
        int st = FxHud.bossState(10, FxHud.PHASE_TUG, true, false);
        assertEquals(10, st & 255);
        assertEquals(FxHud.PHASE_TUG, (st >> 8) & 15);
        assertTrue((st & FxHud.STATE_ENRAGED) != 0);
        assertEquals(0, st & FxHud.STATE_WEAK);
        assertEquals(0x2312, FxHud.tug(2, 1, 3, 2));
    }

    @Test
    void trailHoldsThenDrains() {
        FxHud.Trail t = new FxHud.Trail();
        assertFalse(t.update(1.0, 0));
        assertTrue(t.update(0.8, 10));
        assertEquals(1.0, t.trail(), 1e-9);
        assertEquals(1.0, t.shown(10 + FxHud.TRAIL_DELAY), 1e-9);
        assertEquals(0.8, t.shown(10 + FxHud.TRAIL_DELAY + FxHud.TRAIL_TICKS), 1e-9);
        // A hit while draining re-bases on what is shown, so the bar never jumps up
        long mid = 10 + FxHud.TRAIL_DELAY + FxHud.TRAIL_TICKS / 2;
        double shown = t.shown(mid);
        assertTrue(t.update(0.7, mid));
        assertEquals(shown, t.trail(), 1e-9);
        // Healing above the trail lifts it
        assertFalse(t.update(0.95, mid + 100));
        assertEquals(0.95, t.trail(), 1e-9);
    }
}
