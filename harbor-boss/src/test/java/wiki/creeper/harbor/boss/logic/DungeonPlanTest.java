package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossContent;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;

/** Random dungeon plans from the repository's sunken palace, affixes and long glyph orders. */
class DungeonPlanTest {

    private static DungeonDef palace() {
        Path dir = Path.of("..", "content");
        assumeTrue(Files.isDirectory(dir), "content 폴더가 없습니다");
        ContentLoader loader = new ContentLoader();
        CoreContent.register(loader);
        BossContent.TYPES.forEach(loader::register);
        Result<ContentSnapshot, ValidationErrors> result = loader.load(dir);
        assumeTrue(result instanceof Result.Ok, "콘텐츠 오류");
        ContentSnapshot snapshot = ((Result.Ok<ContentSnapshot, ValidationErrors>) result).value();
        return snapshot.get(DungeonDef.TYPE, HarborId.parse("dungeon/sunken_palace")).orElseThrow();
    }

    @Test
    void planFollowsTheLayout() {
        DungeonDef def = palace();
        Set<List<String>> middles = new HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            List<DungeonPlan.Slot> plan = DungeonPlan.roll(def, seed);
            assertEquals(7, plan.size());
            assertEquals("start", fixed(plan, 0).group());
            List<String> middle =
                    List.of(fixed(plan, 1).group(), fixed(plan, 2).group(), fixed(plan, 3).group());
            assertEquals(Set.of("puzzle", "course", "battle"), Set.copyOf(middle));
            middles.add(middle);
            DungeonDef.Room mid = fixed(plan, 4);
            assertEquals("boss_mid", mid.group());
            assertEquals(DungeonDef.Objective.BOSS, mid.objective());
            DungeonPlan.Branch branch = assertInstanceOf(DungeonPlan.Branch.class, plan.get(5));
            assertEquals("vault", branch.first().group());
            assertEquals("crypt", branch.second().group());
            DungeonDef.Room last = fixed(plan, 6);
            assertEquals("finale", last.group());
            assertEquals("harbor:boss/throne_kraken", String.valueOf(last.boss()));
            // no room twice in one run
            Set<String> ids = new HashSet<>();
            plan.forEach(s -> s.options().forEach(r -> assertTrue(ids.add(r.id()), r.id())));
            assertEquals(plan, DungeonPlan.roll(def, seed), "same seed, same plan");
        }
        assertEquals(6, middles.size(), "every order of the three middle groups shows up");
    }

    private static DungeonDef.Room fixed(List<DungeonPlan.Slot> plan, int i) {
        return assertInstanceOf(DungeonPlan.Fixed.class, plan.get(i)).room();
    }

    @Test
    void affixesAreFixedPerDay() {
        DungeonDef def = palace();
        LocalDate day = LocalDate.of(2026, 12, 5);
        List<DungeonDef.Affix> a = DungeonPlan.today(def, day);
        assertEquals(2, a.size());
        assertNotEquals(a.get(0).id(), a.get(1).id());
        assertEquals(a, DungeonPlan.today(def, day));
        Set<List<String>> seen = new HashSet<>();
        for (int d = 0; d < 30; d++) {
            seen.add(
                    DungeonPlan.today(def, day.plusDays(d)).stream()
                            .map(DungeonDef.Affix::id)
                            .toList());
        }
        assertTrue(seen.size() > 5, "affixes change from day to day");
        double m = DungeonPlan.rewardMultiplier(a, 0.4);
        assertEquals(1.4 + a.get(0).reward() + a.get(1).reward(), m, 1e-9);
    }

    @Test
    void longGlyphOrdersRepeatWithoutDoubles() {
        List<Integer> glyphs = List.of(1, 2, 3, 4);
        for (long seed = 0; seed < 50; seed++) {
            List<Integer> order = DungeonPlan.glyphOrder(glyphs, 6, seed);
            assertEquals(6, order.size());
            assertEquals(Set.of(1, 2, 3, 4), Set.copyOf(order.subList(0, 4)));
            for (int i = 1; i < order.size(); i++) {
                assertNotEquals(order.get(i - 1), order.get(i));
            }
            GlyphSequence seq = new GlyphSequence(order);
            GlyphSequence.Press last = null;
            for (int g : order) {
                last = seq.press(g);
            }
            assertEquals(GlyphSequence.Press.SOLVED, last, "a repeated glyph can be pressed again");
        }
        assertEquals(4, DungeonPlan.glyphOrder(glyphs, 4, 7).size());
    }

    @Test
    void repeatedPartOfAGlyphOrderCanFail() {
        GlyphSequence seq = new GlyphSequence(List.of(1, 2, 3, 4, 2, 1));
        for (int g : List.of(1, 2, 3)) {
            assertEquals(GlyphSequence.Press.CORRECT, seq.press(g));
        }
        assertEquals(GlyphSequence.Press.REPEAT, seq.press(1), "lit glyph while one is unlit");
        assertEquals(GlyphSequence.Press.CORRECT, seq.press(4));
        assertEquals(GlyphSequence.Press.REPEAT, seq.press(4), "double press");
        assertEquals(GlyphSequence.Press.CORRECT, seq.press(2));
        assertEquals(GlyphSequence.Press.REPEAT, seq.press(2), "double press");
        assertEquals(GlyphSequence.Press.WRONG, seq.press(3), "every glyph is lit: a mistake");
        assertEquals(0, seq.progress());
    }
}
