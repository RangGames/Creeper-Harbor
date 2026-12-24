package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.quest.content.BoardRules;
import wiki.creeper.harbor.quest.content.ChronicleDef;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.ProgressRules;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Rewards.AffinityReward;
import wiki.creeper.harbor.quest.content.TaleBranch;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.TaleMemory;

class QuestContentTest {

    @TempDir Path root;
    ContentLoader loader;

    @BeforeEach
    void setUp() throws IOException {
        loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        write("regions.yml", "[]\n");
        write("balance.yml", "jobs: {quality_cap: {1: 3, 2: 4, 3: 5}}\n");
        write("messages_ko.yml", "quest: {}\n");
    }

    void write(String file, String text) throws IOException {
        Path p = root.resolve(file);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text, StandardCharsets.UTF_8);
    }

    Result<ContentSnapshot, ValidationErrors> load() {
        return loader.load(root);
    }

    static String errors(Result<ContentSnapshot, ValidationErrors> r) {
        return r instanceof Result.Err<ContentSnapshot, ValidationErrors> err
                ? err.error().format()
                : "";
    }

    @Test
    void parsesMainQuestWithDefaults() throws IOException {
        write(
                "quests/main.yml",
                """
                - id: quest/main/ch1_a
                  name: A
                  type: main
                  chapter: 1
                  end_npc: npc/bawi
                  objectives:
                    - {key: fish, type: catch, target: "grade:uncommon+", count: 3, quality_min: 2}
                    - {type: talk, target: any, npc: npc/bawi}
                    - {key: give, type: deliver, target: any, count: 2}
                  rewards: {gold: 100, mulbineul: 3, chronicle: k}
                """);
        write(
                "chronicle.yml",
                "chapters: [{chapter: 1, name: c1, final: quest/main/ch1_a}]\npieces: [{id: k, chapter: 1, name: key}]\n");
        write("progress.yml", "climax: {chapter: 1}\n");
        Result<ContentSnapshot, ValidationErrors> r = load();
        assertTrue(r.isOk(), errors(r));
        QuestDef q =
                r.orThrow().get(QuestDef.TYPE, HarborId.parse("quest/main/ch1_a")).orElseThrow();
        assertEquals(QuestType.MAIN, q.type());
        assertEquals(ObjectiveMode.SEQUENCE, q.mode());
        assertFalse(q.abandonable());
        assertEquals("o2", q.objectives().get(1).key());
        assertEquals(Target.Kind.GRADE, q.objectives().getFirst().target().kind());
        assertTrue(q.objectives().getFirst().target().orAbove());
        ChronicleDef chronicle = r.orThrow().single(ChronicleDef.TYPE);
        assertEquals(3, chronicle.recapMulbineul());
        // One defined piece does not make the full chronicle (chapters 1~7)
        assertEquals(ChronicleDef.DEFAULT_REQUIRED_PIECES, chronicle.totalPieces());
    }

    @Test
    void rejectsQualityAboveTierCap() throws IOException {
        write(
                "quests/a.yml",
                """
                - id: quest/region/a
                  name: A
                  type: region
                  objectives: [{type: catch, target: any, quality_min: 4}]
                """);
        assertFalse(load().isOk());
    }

    @Test
    void rejectsPrerequisiteCycle() throws IOException {
        write(
                "quests/a.yml",
                """
                - {id: quest/region/a, name: A, type: region, requires: {quests: [quest/region/b]}, objectives: [{type: catch}]}
                - {id: quest/region/b, name: B, type: region, requires: {quests: [quest/region/a]}, objectives: [{type: catch}]}
                """);
        assertTrue(errors(load()).contains("순환"));
    }

    @Test
    void rejectsDeliverBeforeTrackedInSequence() throws IOException {
        write(
                "quests/a.yml",
                """
                - id: quest/main/ch1_a
                  name: A
                  type: main
                  chapter: 1
                  end_npc: npc/bawi
                  objectives: [{type: deliver, target: any}, {type: catch}]
                """);
        assertTrue(errors(load()).contains("deliver"));
    }

    @Test
    void boardQuestNeedsPoolAndUsesBoardDefaults() throws IOException {
        write(
                "quests/a.yml",
                """
                - {id: quest/daily/a, name: A, type: daily, objectives: [{type: catch}]}
                - {id: quest/daily/b, name: B, type: daily, pool: {board: daily}, objectives: [{type: catch}]}
                """);
        assertTrue(errors(load()).contains("pool"));
        write(
                "quests/a.yml",
                """
                - {id: quest/daily/b, name: B, type: daily, pool: {board: daily}, objectives: [{type: catch}]}
                """);
        Result<ContentSnapshot, ValidationErrors> r = load();
        assertTrue(r.isOk(), errors(r));
        QuestDef q = r.orThrow().get(QuestDef.TYPE, HarborId.parse("quest/daily/b")).orElseThrow();
        assertEquals(-1, q.rewards().gold());
        assertEquals(-1, q.rewards().reputation());
    }

    @Test
    void parsesShorthandObjectives() throws IOException {
        write(
                "quests/a.yml",
                """
                - id: quest/region/a
                  name: A
                  type: region
                  end_npc: npc/bawi
                  objectives:
                    - {catch: "grade:rare+", count: 2}
                    - {talk: npc/bawi}
                    - {job_level: 5}
                    - {key: custom, visit: "point:harbor_main,1,2,3,4"}
                """);
        Result<ContentSnapshot, ValidationErrors> r = load();
        assertTrue(r.isOk(), errors(r));
        QuestDef q = r.orThrow().get(QuestDef.TYPE, HarborId.parse("quest/region/a")).orElseThrow();
        var o = q.objectives();
        assertEquals("catch", o.get(0).type());
        assertEquals("catch_grade_rare", o.get(0).key());
        assertEquals(2, o.get(0).count());
        assertEquals(Target.Kind.GRADE, o.get(0).target().kind());
        assertEquals("talk_bawi", o.get(1).key());
        assertEquals("job_level", o.get(2).key());
        assertEquals(5, o.get(2).count());
        assertEquals("custom", o.get(3).key());
        assertEquals(Target.Kind.POINT, o.get(3).target().kind());
    }

    @Test
    void rejectsShorthandWithTargetOrTwoTypes() throws IOException {
        write(
                "quests/a.yml",
                "- {id: quest/region/a, name: A, type: region, objectives: [{catch: any, target: any}]}\n");
        assertTrue(errors(load()).contains("축약형"));
        write(
                "quests/a.yml",
                "- {id: quest/region/a, name: A, type: region, objectives: [{catch: any, boss: any}]}\n");
        assertTrue(errors(load()).contains("두 개"));
    }

    @Test
    void rejectsUnknownObjectiveType() throws IOException {
        write(
                "quests/a.yml",
                "- {id: quest/region/a, name: A, type: region, objectives: [{type: dance}]}\n");
        assertTrue(errors(load()).contains("dance"));
    }

    @Test
    void climaxChapterMustBeInChronicle() throws IOException {
        write(
                "quests/main.yml",
                """
                - id: quest/main/ch1_a
                  name: A
                  type: main
                  chapter: 1
                  objectives: [{type: visit, target: "point:w,0,0,0,4"}]
                """);
        write(
                "chronicle.yml",
                "chapters: [{chapter: 1, name: c1, final: quest/main/ch1_a}]\npieces: []\n");
        // progress.yml absent: the default climax chapter 7 is not in the chronicle
        assertTrue(errors(load()).contains("climax.chapter"));
        write("progress.yml", "climax: {chapter: 1}\n");
        assertTrue(load().isOk(), errors(load()));
    }

    @Test
    void parsesReleaseObjectiveWithoutQuality() throws IOException {
        write(
                "quests/a.yml",
                """
                - id: quest/region/a
                  name: A
                  type: region
                  objectives: [{key: r, type: release, target: "grade:rare+", count: 1}]
                - id: quest/region/b
                  name: B
                  type: region
                  objectives: [{release: any}]
                """);
        Result<ContentSnapshot, ValidationErrors> r = load();
        assertTrue(r.isOk(), errors(r));
        QuestDef b = r.orThrow().get(QuestDef.TYPE, HarborId.parse("quest/region/b")).orElseThrow();
        assertEquals("release", b.objectives().getFirst().type());
        write(
                "quests/a.yml",
                """
                - id: quest/region/a
                  name: A
                  type: region
                  objectives: [{type: release, target: any, quality_min: 2}]
                """);
        assertTrue(errors(load()).contains("quality_min"));
    }

    /**
     * The repository's main story is one chain in chapter order: every main quest but the prologue
     * needs an earlier main quest, every chronicle chapter 0~8 has its final, the climax chapter is
     * there and the seven truth pieces exist (so the chronicle title can be earned).
     */
    @Test
    void repositoryMainStoryIsChainedInOrder() {
        Path content = Path.of("..", "content");
        if (!Files.isDirectory(content)) {
            return;
        }
        ContentLoader real = new ContentLoader();
        CoreContent.register(real);
        QuestContent.register(real);
        ContentSnapshot s = real.load(content).orThrow();
        var quests = s.all(QuestDef.TYPE);
        for (QuestDef q : quests.values()) {
            if (!q.main() || q.chapter() == 0) {
                continue;
            }
            assertFalse(q.requires().quests().isEmpty(), q.id() + " has no prerequisite");
            for (var pre : q.requires().quests()) {
                QuestDef p = quests.get(pre.id());
                assertTrue(
                        p != null && p.main() && p.chapter() <= q.chapter(), q.id() + " <- " + pre);
            }
        }
        ChronicleDef chronicle = s.single(ChronicleDef.TYPE);
        for (int ch = 0; ch <= 8; ch++) {
            var c = chronicle.chapter(ch);
            assertTrue(c.isPresent(), "chapter " + ch);
            assertTrue(quests.containsKey(c.get().finalQuest().id()), "final of " + ch);
        }
        assertEquals(ChronicleDef.DEFAULT_REQUIRED_PIECES, chronicle.pieces().size());
        assertTrue(chronicle.chapter(s.single(ProgressRules.TYPE).chapter()).isPresent());
    }

    /**
     * The repository's actual content (quests/*.yml, board, chronicle, progress) passes the same
     * loader as the server.
     */
    @Test
    void repositoryContentLoads() {
        Path content = Path.of("..", "content");
        if (!Files.isDirectory(content)) {
            return;
        }
        ContentLoader real = new ContentLoader();
        CoreContent.register(real);
        QuestContent.register(real);
        Result<ContentSnapshot, ValidationErrors> r = real.load(content);
        assertTrue(r.isOk(), errors(r));
        ContentSnapshot s = r.orThrow();
        assertTrue(s.all(QuestDef.TYPE).size() >= 10);
        assertEquals(7, s.single(BoardRules.TYPE).ladder().size());
    }

    private void writeTale(String field) throws IOException {
        write(
                "quests/tales.yml",
                """
                - id: quest/region/tale_test
                  name: Test
                  type: region
                  objectives_mode: sequence
                  objectives:
                    - {key: step1, type: talk, target: npc/first}
                    - {key: interlude, type: fieldwork, %s}
                    - {key: step2, type: talk, target: npc/second}
                    - {key: home, type: talk, target: npc/third}
                """
                        .formatted(field));
    }

    @Test
    void readyReportsSurviveWhileActivePlayersStillSeeTheNewScene() throws IOException {
        writeTale("target: gesture/look, waypoint: npc/first");
        var loaded = load();
        assertTrue(loaded.isOk(), errors(loaded));
        var q =
                loaded.orThrow()
                        .get(QuestDef.TYPE, HarborId.parse("quest/region/tale_test"))
                        .orElseThrow();
        var prior = Progress.start(1, "once", Progress.Snapshot.NONE, 1L);
        var active = prior.withCounts(java.util.Map.of("step1", 1), 1);
        var ready = prior.withCounts(java.util.Map.of("step1", 1, "step2", 1), 2);
        var migrated = QuestMachine.migrate(q, active, false);
        assertEquals("interlude", QuestMachine.current(q, migrated).getFirst().key());
        assertFalse(QuestMachine.ready(q, migrated));
        var report = QuestMachine.migrate(q, ready, true);
        assertTrue(QuestMachine.ready(q, report));
        assertEquals(report, QuestMachine.migrate(q, report, true));
    }

    @Test
    void rejectsUnknownGestureOrMissingSite() throws IOException {
        writeTale("target: gesture/missing, waypoint: npc/first");
        assertFalse(load().isOk());
        writeTale("target: gesture/tap");
        assertFalse(load().isOk());
    }

    @Test
    void answersStayWithEachObjectiveThroughSaveAndVersionMigration() throws IOException {
        writeTale("target: gesture/look, waypoint: npc/first");
        var q =
                load().orThrow()
                        .get(QuestDef.TYPE, HarborId.parse("quest/region/tale_test"))
                        .orElseThrow();
        var a = new AffinityReward(new NpcId(HarborId.parse("npc/first")), 1);
        var b = new AffinityReward(new NpcId(HarborId.parse("npc/second")), 2);
        var story =
                new TaleBranch(
                        q.id(),
                        null,
                        List.of(
                                new TaleBranch.Decision("step1", a, b),
                                new TaleBranch.Decision("step2", a, b)),
                        List.of());
        var start = Progress.start(0, "once", Progress.Snapshot.NONE, 1L);
        assertEquals(start, TaleMemory.record(start, "step1", 2));
        var first =
                TaleMemory.record(QuestMachine.add(q, start, "step1", 1).progress(), "step1", 2);
        assertEquals(first, TaleMemory.record(first, "step1", 1));
        assertEquals(2, TaleMemory.route(story, "interlude", first, 0));
        assertEquals(0, TaleMemory.ending(story, first));
        var field = QuestMachine.add(q, first, "interlude", 1).progress();
        var second =
                TaleMemory.record(QuestMachine.add(q, field, "step2", 1).progress(), "step2", 1);
        var saved =
                QuestMachine.migrate(
                        q, Progress.fromJson(second.withPaid(Progress.PAID_GRANT).toJson()));
        assertEquals(1, TaleMemory.ending(story, saved));
        assertEquals(2, TaleMemory.route(story, "interlude", saved, 0));
        assertEquals(List.of(b, a), TaleMemory.bonuses(story, saved));
        assertTrue(saved.paid(Progress.PAID_GRANT));
        assertTrue(TaleMemory.bonuses(story, start).isEmpty());
    }

    @Test
    void oldPlayersNeverHaveToHonorAnUnmadePromise() throws IOException {
        write(
                "quests/finale.yml",
                """
                 - id: quest/region/tale_finale
                   name: Finale
                   type: region
                   objectives_mode: sequence
                   objectives:
                     - {key: promise, type: fieldwork, target: gesture/fit, waypoint: npc/first}
                     - {key: step1, type: talk, target: npc/second}
                 """);
        var q =
                load().orThrow()
                        .get(QuestDef.TYPE, HarborId.parse("quest/region/tale_finale"))
                        .orElseThrow();
        var old = Progress.start(0, "once", Progress.Snapshot.NONE, 1L);
        var migrated = QuestMachine.migrate(q, old, false);
        assertEquals("step1", QuestMachine.current(q, migrated).getFirst().key());
        assertEquals(1, TaleMemory.start(q, old, 0).count("promise"));
        for (int prior : List.of(1, 2)) {
            var active =
                    QuestMachine.migrate(
                            q, Progress.fromJson(TaleMemory.start(q, old, prior).toJson()));
            assertEquals(prior, active.count(TaleMemory.PRIOR));
            assertEquals("promise", QuestMachine.current(q, active).getFirst().key());
        }
        var earned = old.withCounts(java.util.Map.of("step1", 1), 1);
        assertTrue(QuestMachine.ready(q, QuestMachine.migrate(q, earned, true)));
    }
}
