package wiki.creeper.harbor.fishing.present;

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
import wiki.creeper.harbor.common.model.Grade;

/** Fishing slots and kinds mirrored in fx_fishing.glsl, and their encodings. */
class FishingFxTest {

    private static final Path SHADER =
            Path.of(
                    "../harbor-common/src/main/resources/harbor-pack/assets/harbor/shaders/include/fx_fishing.glsl");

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
    void constantsMatchTheShader() throws Exception {
        Map<String, Integer> glsl = glslInts(SHADER);
        int checked = 0;
        for (Field f : FishingFx.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            assertTrue(glsl.containsKey(f.getName()), "fx_fishing.glsl에 없음: " + f.getName());
            assertEquals(f.getInt(null), glsl.get(f.getName()), f.getName());
            checked++;
        }
        assertEquals(checked, glsl.size(), "glsl constants without a Java twin");
        assertTrue(checked > 40, "checked " + checked);
    }

    @Test
    void slotsAndKindsStayInTheirRanges() {
        assertTrue(FishingFx.FI_STAMP < FxShared.FISH_SIZE);
        assertTrue(FishingFx.FI_FISH + 2 < FishingFx.FI_SHAPE);
        for (int k : new int[] {FishingFx.FK_SPLASH, FishingFx.FK_HALO, FishingFx.FK_MEASURE}) {
            assertTrue(k >= FxShared.K_FISHING_FIRST && k <= FxShared.K_FISHING_LAST, "kind " + k);
        }
    }

    @Test
    void stateIsNeverZeroWhileLive() {
        int st =
                FishingFx.state(
                        FishingFx.FI_PHASE_WAIT, Grade.COMMON, false, 0, false, false, false);
        assertTrue(st != 0);
        int full =
                FishingFx.state(
                        FishingFx.FI_PHASE_FIGHT,
                        Grade.MYTHIC,
                        true,
                        FishingFx.FI_PAT_JUMP,
                        true,
                        true,
                        true);
        assertEquals(FishingFx.FI_PHASE_FIGHT, full & FishingFx.FI_PHASE_MASK);
        assertEquals(5, (full >> FishingFx.FI_GRADE_SHIFT) & FishingFx.FI_GRADE_MASK);
        assertEquals(
                FishingFx.FI_PAT_JUMP,
                (full >> FishingFx.FI_PATTERN_SHIFT) & FishingFx.FI_PATTERN_MASK);
        assertTrue((full & FishingFx.FI_SKY) != 0 && (full & FishingFx.FI_TINT) != 0);
        assertTrue(full <= 0xFFFF);
    }

    @Test
    void shapeAndCardEncodings() {
        int shape = FishingFx.shape(Math.PI, 2.5);
        assertEquals(128, shape >> 8);
        assertEquals(40, shape & 0xFF);
        assertEquals(255, FishingFx.shape(0, 100) & 0xFF);
        int grade = FishingFx.cardGrade(Grade.LEGENDARY, 5, true);
        assertEquals(4, grade & 0xF);
        assertEquals(5, (grade >> FishingFx.FC_STARS_SHIFT) & 0xF);
        assertTrue((grade & FishingFx.FC_FIRST) != 0);
        assertEquals(1234, FishingFx.cardSize(123.4));
        assertEquals(0xF5C542, FishingFx.rgb("#f5c542"));
        assertEquals(0xFFFFFF, FishingFx.rgb("bad"));
        int hud =
                FishingFx.hudState(
                        true,
                        false,
                        FishingFx.FH_DIR_RIGHT,
                        FishingFx.FI_PAT_DASH,
                        Grade.EPIC,
                        true);
        assertEquals(3, (hud >> FishingFx.FH_GRADE_SHIFT) & 0xF);
        assertEquals(FishingFx.FH_DIR_RIGHT, (hud >> FishingFx.FH_DIR_SHIFT) & 3);
        assertEquals(FishingFx.FI_PAT_DASH, (hud >> FishingFx.FH_PATTERN_SHIFT) & 0xF);
        assertEquals(FishingFx.pattern("JUMP"), FishingFx.FI_PAT_JUMP);
    }
}
