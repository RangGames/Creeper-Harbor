package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.quest.content.ProgressRules;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.logic.CatchFacts;
import wiki.creeper.harbor.quest.logic.ClimaxMath;
import wiki.creeper.harbor.quest.logic.Matchers;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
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
    void catfishSummonRequiresThreeRodCatchesAndOnlyCreditsTheRightBossOnce() {
        var quest =
                shipped()
                        .get(QuestDef.TYPE, HarborId.parse("quest/main/ch2_the_thing"))
                        .orElseThrow();
        var progress = Progress.start(0, "once", Progress.Snapshot.NONE, 0);
        var bait = QuestMachine.current(quest, progress).getFirst();
        var region = RegionId.parse("region/harbor");
        var fish = FishId.parse("fish/celebration_red_snapper");
        assertFalse(
                Matchers.matchesFish(
                        bait, CatchFacts.fish(fish, Grade.COMMON, region, 1, 34, false)));
        assertFalse(
                Matchers.matchesFish(
                        bait, CatchFacts.fish(fish, Grade.UNCOMMON, region, 1, 34, true)));
        assertTrue(
                Matchers.matchesFish(
                        bait, CatchFacts.fish(fish, Grade.UNCOMMON, region, 1, 34, false)));
        for (int count = 0; count < 3; count++) {
            assertEquals(List.of(bait), QuestMachine.current(quest, progress));
            assertFalse(QuestMachine.add(quest, progress, "boss", 1).changed());
            progress = QuestMachine.add(quest, progress, bait.key(), 1).progress();
        }

        progress = QuestMachine.migrate(quest, Progress.fromJson(progress.toJson()));
        var boss = QuestMachine.current(quest, progress).getFirst();
        assertEquals("boss", boss.key());
        assertTrue(Matchers.matchesId(boss, HarborId.parse("boss/swamp_catfish")));
        assertFalse(Matchers.matchesId(boss, HarborId.parse("boss/trench_lord_story")));
        assertFalse(QuestMachine.ready(quest, progress));
        progress = QuestMachine.add(quest, progress, boss.key(), 1).progress();
        assertTrue(QuestMachine.ready(quest, progress));
        assertTrue(QuestMachine.current(quest, progress).isEmpty());
        assertFalse(QuestMachine.add(quest, progress, boss.key(), 1).changed());
    }

    @Test
    void everyHermitGreetingOffersTheFreeSummonOnlyDuringTheBossObjective() {
        var loader = new ContentLoader();
        loader.register(DialogDef.TYPE);
        var tree =
                loader.load(Path.of("../content"))
                        .orThrow()
                        .get(DialogDef.TYPE, HarborId.parse("dialog/hermit"))
                        .orElseThrow();
        assertEquals(3, tree.entries().size());
        for (var entry : tree.entries()) {
            var summon =
                    tree.nodes().get(entry.node()).options().stream()
                            .filter(option -> option.label().equals("npc.dialog.option.lure_gnome"))
                            .toList();
            assertEquals(1, summon.size(), entry.node());
            var option = summon.getFirst();
            assertEquals(1, option.conditions().size());
            var guard = option.conditions().getFirst();
            assertEquals("quest:state", guard.key());
            assertEquals("quest/main/ch2_the_thing", guard.args().string("quest").orElseThrow());
            assertEquals("active", guard.args().string("state").orElseThrow());
            assertEquals("boss", guard.args().string("objective").orElseThrow());
            assertEquals(1, option.actions().size());
            var action = option.actions().getFirst();
            assertEquals("boss:start", action.key());
            assertEquals("boss/swamp_catfish", action.args().string("boss").orElseThrow());
        }
    }

    @Test
    void fieldSurveysRequireLocalRodCatchesBeforeReporting() {
        var snapshot = shipped();
        record Trip(String id, String area, int fish, int percent) {}
        for (var trip :
                List.of(
                        new Trip("ch2_swamp_path", "swamp", 5, 0),
                        new Trip("ch2_hermit_riddle", "harbor", 3, 0),
                        new Trip("ch3_coral_invite", "coral_isles", 6, 0),
                        new Trip("ch5_northern_hunter", "frost_fjord", 6, 15),
                        new Trip("ch6_trench_scholar", "ash_trench", 7, 15))) {
            var q =
                    snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/" + trip.id()))
                            .orElseThrow();
            var steps = q.objectives();
            var start = steps.getFirst();
            var survey = steps.get(1);
            var report = steps.getLast();
            assertEquals("talk", report.type());
            assertEquals("catch", survey.type());
            assertEquals(trip.fish(), survey.count());
            var here = RegionId.parse("region/" + trip.area());
            var elsewhere = RegionId.parse("region/void_sea");
            var species = FishId.parse("fish/harbor_mackerel");
            assertTrue(
                    Matchers.matchesFish(
                            survey, CatchFacts.fish(species, Grade.COMMON, here, 1, 20, false)));
            assertFalse(
                    Matchers.matchesFish(
                            survey,
                            CatchFacts.fish(species, Grade.COMMON, elsewhere, 1, 20, false)));
            assertFalse(
                    Matchers.matchesFish(
                            survey, CatchFacts.fish(species, Grade.COMMON, here, 1, 20, true)));
            var p = Progress.start(0, "once", Progress.Snapshot.NONE, 0);
            assertFalse(QuestMachine.add(q, p, survey.key(), trip.fish()).changed());
            p = QuestMachine.migrate(q, p.withCounts(Map.of(start.key(), 1), 1));
            p = QuestMachine.add(q, p, survey.key(), trip.fish() - 1).progress();
            p = Progress.fromJson(p.toJson());
            assertFalse(QuestMachine.add(q, p, report.key(), 1).changed());
            p = QuestMachine.add(q, p, survey.key(), 1).progress();
            if (trip.percent() > 0) {
                var book = steps.get(2);
                assertEquals("collection", book.type());
                assertEquals("season", book.scope());
                assertEquals(here.id(), book.target().id());
                p = QuestMachine.set(q, p, book.key(), trip.percent() - 1).progress();
                assertFalse(QuestMachine.add(q, p, report.key(), 1).changed());
                p = QuestMachine.set(q, p, book.key(), trip.percent()).progress();
            } else if (trip.area().equals("harbor")) {
                var lookout = steps.get(2);
                assertTrue(Matchers.matchesVisit(lookout, null, "harbor_main", -100, 83, -41));
                assertFalse(QuestMachine.add(q, p, report.key(), 1).changed());
                p = QuestMachine.add(q, p, lookout.key(), 1).progress();
            }
            assertTrue(QuestMachine.ready(q, QuestMachine.add(q, p, report.key(), 1).progress()));
        }
    }

    @Test
    void depotKeepsCatfishProgressAndCreditsExistingSeasonEntries() {
        var q =
                shipped()
                        .get(QuestDef.TYPE, HarborId.parse("quest/main/ch4_powder_depot"))
                        .orElseThrow();
        var book = q.objectives().getLast();
        assertEquals("collection", book.type());
        assertEquals("season", book.scope());
        assertEquals(HarborId.parse("region/lava_lake"), book.target().id());
        var saved =
                Progress.start(0, "once", Progress.Snapshot.NONE, 0)
                        .withCounts(Map.of("depot", 1, "catfish", 1), 2);
        var p = QuestMachine.migrate(q, saved);
        assertFalse(QuestMachine.ready(q, QuestMachine.set(q, p, book.key(), 19).progress()));
        assertTrue(QuestMachine.ready(q, QuestMachine.set(q, p, book.key(), 20).progress()));
    }

    @Test
    void bawiLessonsPreserveEarlierCatchesAndCountIndependentTasks() {
        var snapshot = shipped();
        var cast =
                snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/ch1_first_cast"))
                        .orElseThrow();
        assertEquals(1, cast.objectives().size());
        var fish = cast.objectives().getFirst();
        assertEquals("catch", fish.type());
        assertEquals(Target.Kind.ANY, fish.target().kind());
        assertEquals(3, fish.count());
        var old = Progress.start(0, "", Progress.Snapshot.NONE, 0);
        var moved = QuestMachine.migrate(cast, old.withCounts(Map.of("mackerel", 2), 0));
        assertFalse(QuestMachine.ready(cast, moved));
        assertTrue(
                QuestMachine.ready(cast, QuestMachine.add(cast, moved, fish.key(), 1).progress()));
        assertTrue(
                QuestMachine.ready(
                        cast,
                        QuestMachine.migrate(
                                cast, old.withCounts(Map.of("mackerel", 3, "any_fish", 1), 1))));
        for (var type : List.of("red_crab", "gather")) {
            var lesson =
                    snapshot.get(QuestDef.TYPE, HarborId.parse("quest/region/bawi_" + type))
                            .orElseThrow();
            var task = lesson.objectives().getFirst();
            assertEquals(type, task.type());
            int count = type.equals("gather") ? 3 : 1;
            var progress = Progress.start(lesson.hash(), "", Progress.Snapshot.NONE, 0);
            for (int i = 0; i < count; i++) {
                assertFalse(QuestMachine.ready(lesson, progress));
                progress = QuestMachine.add(lesson, progress, task.key(), 1).progress();
            }
            assertTrue(QuestMachine.ready(lesson, progress));
        }
    }

    @Test
    void bothPromotionTestsLeadToTheirStoryChapters() {
        var snapshot = shipped();
        assertFalse(check(snapshot, "main/ch4_fire_ship_rumor", new Veteran(1, 1, false)).met());
        assertTrue(check(snapshot, "main/ch4_fire_ship_rumor", new Veteran(1, 2, false)).met());
        for (int tier : List.of(2, 3)) {
            String name = tier == 2 ? "second" : "third";
            var quest =
                    snapshot.get(QuestDef.TYPE, HarborId.parse("quest/job/" + name + "_advance"))
                            .orElseThrow();
            assertEquals(tier - 1, quest.requires().jobTier());
            assertEquals(tier == 2 ? 30 : 60, quest.requires().level());
            assertEquals(NpcId.parse("npc/bawi"), quest.startNpc());
            assertEquals(quest.startNpc(), quest.endNpc());
            assertEquals(tier, quest.rewards().jobAdvance());
            var progress = Progress.start(quest.hash(), "", Progress.Snapshot.NONE, 0);
            assertFalse(QuestMachine.ready(quest, progress));
            for (var o : quest.objectives()) {
                if (o.qualityMin() != null) assertTrue(o.qualityMin().stars() <= tier + 1);
                if (o.tracked())
                    progress = QuestMachine.add(quest, progress, o.key(), o.count()).progress();
                else {
                    assertEquals("deliver", o.type());
                    assertEquals(2, o.count());
                    assertEquals(1, QuestMachine.visibleCount(o, 0, 0, Map.of(o.key(), 1)));
                    assertEquals(2, QuestMachine.visibleCount(o, 0, 0, Map.of()));
                }
            }
            assertTrue(QuestMachine.ready(quest, progress));
        }
    }

    @Test
    void chapterFourNeedsThePreviousChapterAndAwardsBothEntryItems() {
        var snapshot = shipped();
        var exam =
                snapshot.get(QuestDef.TYPE, HarborId.parse("quest/job/second_advance"))
                        .orElseThrow();
        assertTrue(exam.requires().quests().isEmpty());
        assertEquals(0, exam.requires().week());
        assertEquals(2, exam.objective("deliver").orElseThrow().count());
        assertEquals(500, exam.rewards().exp());
        assertEquals(5, exam.rewards().mulbineul());

        var first =
                snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/ch4_fire_ship_rumor"))
                        .orElseThrow();
        assertEquals(
                List.of(QuestId.parse("quest/main/ch3_kept_promise")), first.requires().quests());
        assertEquals(30, first.requires().level());
        assertEquals(2, first.requires().jobTier());
        assertEquals(0, first.requires().week());
        assertEquals(NpcId.parse("npc/iseul"), first.startNpc());
        assertEquals(NpcId.parse("npc/bawi"), first.endNpc());
        assertEquals(
                Map.of(
                        ItemId.parse("item/rod/heatproof"),
                        1,
                        ItemId.parse("item/gear/heat_boots"),
                        1),
                first.rewards().items().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(i -> i.item(), i -> i.amount())));

        var voyage =
                snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/ch4_into_the_nether"))
                        .orElseThrow();
        assertEquals(List.of(first.id()), voyage.requires().quests());
        assertEquals(first.endNpc(), voyage.startNpc());
        assertEquals(6, voyage.objective("lava_fish").orElseThrow().count());
    }

    @Test
    void theQualifyingBassCountsAsAnUncommonCatchEvenWhenItIsTheTenth() {
        var quest =
                shipped()
                        .get(QuestDef.TYPE, HarborId.parse("quest/job/second_advance"))
                        .orElseThrow();
        var bass = FishId.parse("fish/storm_sea_bass");
        var harbor = RegionId.parse("region/harbor");
        var target = quest.objective("storm_bass").orElseThrow();
        assertFalse(
                Matchers.matchesFish(
                        target, CatchFacts.fish(bass, Grade.UNCOMMON, harbor, 2, 65, false)));
        assertFalse(
                Matchers.matchesFish(
                        target, CatchFacts.fish(bass, Grade.UNCOMMON, harbor, 3, 65, true)));
        assertFalse(
                Matchers.matchesFish(
                        target,
                        CatchFacts.fish(
                                bass,
                                Grade.UNCOMMON,
                                RegionId.parse("region/swamp"),
                                3,
                                65,
                                false)));
        for (int previous : List.of(0, 9, 10)) {
            var progress = Progress.start(quest.hash(), "once", Progress.Snapshot.NONE, 0);
            progress = QuestMachine.add(quest, progress, "uncommon", previous).progress();
            var facts = CatchFacts.fish(bass, Grade.UNCOMMON, harbor, 3, 65, false);
            for (var o : QuestMachine.current(quest, progress)) {
                if (Matchers.matchesFish(o, facts))
                    progress = QuestMachine.add(quest, progress, o.key(), 1).progress();
            }
            assertEquals(Math.min(10, previous + 1), progress.count("uncommon"));
            assertEquals(1, progress.count("storm_bass"));
            assertEquals(previous >= 9, QuestMachine.ready(quest, progress));
        }
    }

    @Test
    void examMigrationKeepsOldCatchesBitesAndRewards() {
        var quest =
                shipped()
                        .get(QuestDef.TYPE, HarborId.parse("quest/job/second_advance"))
                        .orElseThrow();
        var snap = new Progress.Snapshot(0, 5, 0, 500, null);
        for (int bass : List.of(0, 1)) {
            var old =
                    Progress.start(quest.hash() - 1, "once", snap, 1234)
                            .withCounts(
                                    java.util.Map.of(
                                            "uncommon",
                                            10,
                                            "storm_bass",
                                            bass,
                                            "@bite/storm_bass/0",
                                            14,
                                            "@landed/deliver",
                                            1),
                                    bass == 0 ? 1 : 3);
            var current = QuestMachine.migrate(quest, old, bass == 1);
            assertEquals(10, current.count("uncommon"));
            assertEquals(bass, current.count("storm_bass"));
            assertEquals(14, current.count("@bite/storm_bass/0"));
            assertEquals(1, current.count("@landed/deliver"));
            assertEquals(bass == 1, QuestMachine.ready(quest, current));
            assertEquals(snap, current.snap());
            assertEquals(1234, current.acceptedAt());
            assertEquals(old.paid(), current.paid());
        }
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
        var sixth =
                snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/ch6_lord_wrath"))
                        .orElseThrow();
        assertTrue(
                sixth.rewards().flags().stream()
                        .anyMatch(
                                f ->
                                        f.flag().equals("story/ch6_done")
                                                && !f.server()
                                                && !f.seasonal()));
        assertEquals(7, rules.chapter());
        assertEquals(3, rules.minClears());
        assertFalse(ClimaxMath.ready(rules, 1, 3, 0));
        assertEquals(1, ClimaxMath.requiredClears(rules, 1));
        assertFalse(ClimaxMath.ready(rules, 0.8, 1, 2));
        assertTrue(ClimaxMath.ready(rules, 0.8, 2, 2));
        assertEquals(3, ClimaxMath.requiredClears(rules, 10));
        assertFalse(ClimaxMath.ready(rules, 0.8, 2, 10));
        assertTrue(ClimaxMath.ready(rules, 0.8, 3, 10));
        assertEquals(3, ClimaxMath.requiredClears(rules, 20));
        assertEquals(4, ClimaxMath.requiredClears(rules, 21));
        assertFalse(ClimaxMath.ready(rules, 0.799, 15, 100));
        assertFalse(ClimaxMath.ready(rules, 0.8, 14, 100));
        assertTrue(ClimaxMath.ready(rules, 0.8, 15, 100));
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
