package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.content.ProgressRules;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.logic.ClimaxMath;
import wiki.creeper.harbor.quest.logic.Requirements;

class StoryProgressionTest {
    private record Veteran(int week, int jobTier, boolean cleared) implements Requirements.Facts {
        @Override
        public boolean completed(QuestId quest) {
            return true;
        }

        @Override
        public int level() {
            return 60;
        }

        @Override
        public boolean playerFlag(String flag) {
            return true;
        }

        @Override
        public boolean serverFlag(String flag) {
            return cleared && flag.equals("climax_done");
        }

        @Override
        public int affinityLevel(NpcId npc) {
            return 5;
        }

        @Override
        public int reputationTier() {
            return 5;
        }
    }

    private static ContentSnapshot shipped() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        var result = loader.load(Path.of("../content"));
        assertTrue(result.isOk(), QuestContentTest.errors(result));
        return result.orThrow();
    }

    private static Requirements.Outcome check(
            ContentSnapshot snapshot, String path, Veteran veteran) {
        var q = snapshot.get(QuestDef.TYPE, HarborId.parse("quest/" + path)).orElseThrow();
        return Requirements.evaluate(q.requires(), veteran);
    }

    @Test
    void evaluatesShippedWeekAndPromotionBoundaries() {
        var snapshot = shipped();
        for (int week : List.of(0, 1, 2, 3, 4, 5, 6)) {
            var veteran = new Veteran(week, 2, false);
            assertTrue(check(snapshot, "main/ch1_first_cast", veteran).met());
            var hunter = check(snapshot, "main/ch5_northern_hunter", veteran);
            var trench = check(snapshot, "main/ch6_trench_scholar", veteran);
            var promotion = check(snapshot, "job/third_advance", veteran);
            assertEquals(week >= 2, hunter.met());
            assertEquals(week >= 4, trench.met());
            assertEquals(week >= 6, promotion.met());
            assertEquals(week >= 2 ? 0 : 2, hunter.lockedWeek());
            assertEquals(week >= 4 ? 0 : 4, trench.lockedWeek());
            assertEquals(week >= 6 ? 0 : 6, promotion.lockedWeek());
        }
        assertFalse(check(snapshot, "main/ch7_ask_the_sea", new Veteran(6, 2, false)).met());
        assertTrue(check(snapshot, "main/ch7_ask_the_sea", new Veteran(6, 3, false)).met());
    }

    @Test
    void distinguishesServerReadinessFromBossCompletion() {
        var snapshot = shipped();
        var rules = snapshot.single(ProgressRules.TYPE);
        assertEquals(7, rules.chapter());
        assertEquals(50, ClimaxMath.requiredClears(rules, 10));
        assertFalse(ClimaxMath.ready(rules, 1, 10, 10));
        assertFalse(ClimaxMath.ready(rules, 0.799, 50, 100));
        assertFalse(ClimaxMath.ready(rules, 0.8, 49, 100));
        assertTrue(ClimaxMath.ready(rules, 0.8, 50, 100));
        assertEquals(51, ClimaxMath.requiredClears(rules, 334));
        assertFalse(ClimaxMath.ready(rules, 0.8, 50, 334));
        assertTrue(ClimaxMath.ready(rules, 0.8, 51, 334));
        var small = new ProgressRules(0.8, 7, 2, 0.15, 5, false);
        assertFalse(ClimaxMath.ready(small, 0.8, 1, 10));
        assertTrue(ClimaxMath.ready(small, 0.8, 2, 10));
        assertFalse(check(snapshot, "main/ch8_lighthouse_relit", new Veteran(6, 3, false)).met());
        assertTrue(check(snapshot, "main/ch8_lighthouse_relit", new Veteran(6, 3, true)).met());
    }
}
