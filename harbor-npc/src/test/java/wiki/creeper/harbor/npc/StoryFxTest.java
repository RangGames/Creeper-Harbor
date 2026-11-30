package wiki.creeper.harbor.npc;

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
import wiki.creeper.harbor.npc.api.StoryFx;

/** Story block slots and kinds, shared with the pack's fx_story.glsl. */
class StoryFxTest {

    private static final Path STORY =
            Path.of(
                    "../harbor-common/src/main/resources/harbor-pack/assets/harbor/shaders/include/fx_story.glsl");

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
        Map<String, Integer> glsl = glslInts(STORY);
        int checked = 0;
        for (Field f : StoryFx.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) {
                continue;
            }
            String key = "ST_" + f.getName();
            assertTrue(glsl.containsKey(key), "fx_story.glsl에 없음: " + key);
            assertEquals(f.getInt(null), glsl.get(key), key);
            checked++;
        }
        assertEquals(glsl.size(), checked, "glsl에만 있는 상수가 있습니다");
    }

    @Test
    void slotsAndKindsStayInTheStoryRange() {
        int[] slots = {
            StoryFx.LIGHT,
            StoryFx.LAMP + 2,
            StoryFx.LIGHT_COLOR,
            StoryFx.BEAM,
            StoryFx.CUT,
            StoryFx.GRADE
        };
        for (int s : slots) {
            assertTrue(s >= FxShared.STORY_BASE && s < FxShared.STORY_BASE + FxShared.STORY_SIZE);
        }
        int[] kinds = {
            StoryFx.K_FADE, StoryFx.K_BARS, StoryFx.K_BEAT, StoryFx.K_IGNITE, StoryFx.K_MARK
        };
        for (int k : kinds) {
            assertTrue(k >= FxShared.K_STORY_FIRST && k <= FxShared.K_STORY_LAST);
        }
    }

    @Test
    void encoding() {
        assertEquals(StoryFx.LIGHT_LIT | 255 << 8, StoryFx.light(StoryFx.LIGHT_LIT, 1.0));
        assertEquals(StoryFx.LIGHT_DARK, StoryFx.light(StoryFx.LIGHT_DARK, 0.0));
        assertEquals(5 << 12 | 240, StoryFx.beam(240, 384));
        assertEquals(4095, StoryFx.beam(9000, 10) & 0xFFF);
        assertEquals(15 << 12, StoryFx.beam(1, 5000) & 0xF000);
        assertEquals(1 | 15 << 1 | 8 << 5 | 15 << 9, StoryFx.cut(true, 1, 0.5, 2));
        assertEquals(0, StoryFx.cut(false, 0, 0, 0));
    }
}
