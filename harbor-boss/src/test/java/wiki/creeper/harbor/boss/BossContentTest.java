package wiki.creeper.harbor.boss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossBalance;
import wiki.creeper.harbor.boss.content.BossContent;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.content.BossType;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationError;
import wiki.creeper.harbor.common.util.ValidationErrors;

/** bosses/*.yml parser and repository content (only errors in files owned by Boss are checked). */
class BossContentTest {

    private static final List<String> OWNED =
            List.of(
                    "bosses/",
                    "dungeons/",
                    "rigs/boss.yml",
                    "rigs/boss/",
                    "items/boss.yml",
                    "fish/boss.yml");

    private static ContentLoader loader() {
        ContentLoader loader = new ContentLoader();
        CoreContent.register(loader);
        BossContent.TYPES.forEach(loader::register);
        loader.addCheck(BossDef.TYPE, BossContent.RIG_CHECK);
        loader.addCheck(BossDef.TYPE, BossContent.FISH_CHECK);
        return loader;
    }

    @Test
    void repositoryContentParses() {
        Path dir = Path.of("..", "content");
        assumeTrue(Files.isDirectory(dir), "content 폴더가 없습니다");
        switch (loader().load(dir)) {
            case Result.Err<ContentSnapshot, ValidationErrors>(ValidationErrors errors) -> {
                List<ValidationError> mine =
                        errors.list().stream()
                                .filter(
                                        e -> {
                                            var pos = e.pos();
                                            String file =
                                                    pos == null
                                                            ? ""
                                                            : pos.file().replace('\\', '/');
                                            return OWNED.stream().anyMatch(file::contains);
                                        })
                                .toList();
                assertTrue(mine.isEmpty(), () -> "Boss 콘텐츠 오류: " + mine);
                assumeTrue(false, "다른 콘텐츠 오류로 건너뜀: " + errors.size() + "건");
            }
            case Result.Ok<ContentSnapshot, ValidationErrors>(ContentSnapshot snapshot) -> {
                BossDef gnome =
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/swamp_catfish"))
                                .orElseThrow();
                assertEquals(BossType.INTRO, gnome.type());
                assertEquals(2000, gnome.hp().base(), 1e-9);
                assertEquals(0.2, gnome.finalTugBelow(), 1e-9);
                assertTrue(gnome.partByBone("head").orElseThrow().weakpoint());
                List<BossDef.Stage> stages =
                        gnome.phase(BossDef.PhaseKind.COUNTER).orElseThrow().stages();
                assertEquals(2, stages.size());
                assertEquals(0.7, stages.get(0).hpBelow(), 1e-9);
                assertEquals(List.of("mud_barrage"), stages.get(0).remove());
                assertEquals(0.4, stages.get(1).hpBelow(), 1e-9);
                assertEquals(List.of("swamp_surge"), stages.get(1).patterns());
                assertEquals(70, stages.get(1).patternGapTicks());
                assertTrue(stages.get(1).enraged());
                BossDef.Counter dive = gnome.pattern("swamp_dive").orElseThrow().counter();
                assertEquals(BossDef.CounterBy.ANCHORS_HOLD, dive.by());
                assertEquals(80, dive.groggyTicks());
                for (BossDef.PatternDef p : gnome.patterns()) {
                    assertTrue(p.counter() != null, () -> "반격 없는 패턴: " + p.id());
                }
                assertMessages(snapshot.single(Messages.TYPE), gnome);
                BossDef.PatternDef barrage = gnome.pattern("mud_barrage").orElseThrow();
                assertEquals(3, barrage.repeat());
                assertEquals(12, barrage.repeatIntervalTicks());
                assertEquals(BossDef.ImpactStyle.MUD, barrage.fx().impact());
                assertEquals(100, gnome.pattern("swamp_dive").orElseThrow().exposeWeakTicks());
                assertTrue(gnome.fx().mist());
                assertEquals(0x5CC96A, gnome.fx().primary());
                BossDef world =
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/green_thunder_fish"))
                                .orElseThrow();
                assertTrue(world.isWorld());
                assertEquals(BossDef.Goal.CALM, world.goal());
                BossDef raid =
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/trench_lord_raid"))
                                .orElseThrow();
                assertEquals(8, raid.loot().pityAfter());
                assertEquals(BossDef.ArenaMode.INSTANCE, raid.arena().mode());
                BossDef story =
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/trench_lord_story"))
                                .orElseThrow();
                assertTrue(story.story());
                assertEquals(BossDef.ArenaMode.FIELD, story.arena().mode());
                assertEquals(1, story.party().min());
                assertEquals(6, raid.party().min());
                assertEquals(10, raid.party().max());
                // Phase 3 bosses (proposed content): every stage and counter message exists and
                // each uses the themed shader looks
                for (String id :
                        List.of(
                                "boss/white_sturgeon",
                                "boss/trench_giant_squid",
                                "boss/flame_king_carp",
                                "boss/void_nebula")) {
                    BossDef b = snapshot.get(BossDef.TYPE, HarborId.parse(id)).orElseThrow();
                    assertMessages(snapshot.single(Messages.TYPE), b);
                    assertEquals(
                            2,
                            b.phase(BossDef.PhaseKind.COUNTER).orElseThrow().stages().size(),
                            id);
                    assertTrue(b.summon() != null, id);
                }
                BossDef carp =
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/flame_king_carp"))
                                .orElseThrow();
                assertEquals(BossType.DIMENSION, carp.type());
                assertEquals(
                        BossDef.ImpactStyle.ERUPT,
                        carp.pattern("lava_geyser").orElseThrow().fx().impact());
                assertEquals(
                        BossDef.TelegraphStyle.FROST,
                        snapshot.get(BossDef.TYPE, HarborId.parse("boss/white_sturgeon"))
                                .orElseThrow()
                                .pattern("ice_break")
                                .orElseThrow()
                                .fx()
                                .telegraph());
                BossBalance bb = new BossBalance(snapshot.single(Balance.TYPE));
                assertEquals(5, bb.weeklyLimit(BossType.INTRO));
                assertEquals(1200, bb.timeLimitSeconds(BossType.RAID));
                assertEquals(10, bb.worldMinParticipants());
            }
        }
    }

    /** Every message key a boss's counters and stages use exists. */
    private static void assertMessages(Messages messages, BossDef boss) {
        List<String> keys = new java.util.ArrayList<>();
        for (BossDef.PatternDef p : boss.patterns()) {
            BossDef.Counter c = p.counter();
            if (c != null) {
                String m = c.message();
                keys.add("boss.groggy." + (m != null ? m : c.by().key()));
                keys.add("boss.counter_hint." + c.by().key());
            }
        }
        for (BossDef.Stage s : boss.phase(BossDef.PhaseKind.COUNTER).orElseThrow().stages()) {
            String m = s.message();
            String group = m == null ? "boss.phase.enrage" : "boss.stage." + m;
            keys.add(group + ".title");
            keys.add(group + ".subtitle");
            keys.add(group + ".chat");
        }
        for (String key : keys) {
            assertTrue(messages.get(key).isPresent(), () -> "messages_ko.yml에 없는 키: " + key);
        }
    }

    @Test
    void parserChecksCountersAndStages() {
        String yaml =
                """
                - id: boss/bad
                  name: 나쁜 보스
                  type: intro
                  region: region/harbor
                  arena: {mode: field, world: harbor_main, slots: [{center: [0, 62, 0], radius: 16}]}
                  hp: {base: 100}
                  rig: rig/boss/gnome
                  parts: [{id: head, bone: head}]
                  phases:
                    - {id: hook}
                    - id: counter
                      patterns: [a]
                      enrage: {hp_below: 0.5}
                      stages: [{hp_below: 0.4, patterns: [b]}, {hp_below: 0.6, remove: [zzz]}]
                    - {id: final_tug, enter: {hp_below: 0.7}}
                  patterns:
                    - {id: a, telegraph: {shape: circle, size: 2}, counter: {by: captain_dodge, groggy: 3}}
                    - {id: b, telegraph: {shape: circle, size: 2}, counter: {by: anchors_hold, groggy: 99, hits: 2}}
                """;
        ValidationErrors errors = new ValidationErrors();
        var node =
                wiki.creeper.harbor.common.yaml.YamlNode.parse(
                                "bosses/bad.yml", new StringReader(yaml), errors)
                        .orElseThrow();
        var ctx = new wiki.creeper.harbor.common.content.ParseContext();
        for (var entry : node.asList()) {
            BossDef.TYPE.parser().parse(entry, ctx);
        }
        String all = errors.list().toString();
        assertTrue(all.contains("charge: true"), all);
        assertTrue(all.contains("groggy"), all);
        assertTrue(all.contains("counter.hits"), all);
        assertTrue(all.contains("enrage는 stages"), all);
        assertTrue(all.contains("큰 것부터"), all);
        assertTrue(all.contains("zzz"), all);
        assertTrue(all.contains("final_tug enter.hp_below보다"), all);
    }

    @Test
    void parserRejectsBadPhasesAndUnusedPatterns() {
        String yaml =
                """
                - id: boss/bad
                  name: 나쁜 보스
                  type: intro
                  region: region/harbor
                  arena: {mode: field, world: harbor_main, slots: [{center: [0, 62, 0], radius: 16}]}
                  hp: {base: 100}
                  rig: rig/boss/gnome
                  parts: [{id: head, bone: head}]
                  phases: [{id: counter, patterns: [nope]}, {id: hook}]
                  patterns: [{id: unused, telegraph: {shape: circle, size: 2}}]
                """;
        ValidationErrors errors = new ValidationErrors();
        var node =
                wiki.creeper.harbor.common.yaml.YamlNode.parse(
                                "bosses/bad.yml", new StringReader(yaml), errors)
                        .orElseThrow();
        var ctx = new wiki.creeper.harbor.common.content.ParseContext();
        for (var entry : node.asList()) {
            var parser = BossDef.TYPE.parser();
            parser.parse(entry, ctx);
        }
        String all = errors.list().toString();
        assertFalse(errors.list().isEmpty());
        assertTrue(all.contains("hook, counter, final_tug"), all);
        assertTrue(all.contains("nope"), all);
        assertTrue(all.contains("unused"), all);
    }

    @Test
    void balanceDefaultsMatchDocument() {
        BossBalance bb = new BossBalance(Balance.of(Map.of()));
        assertEquals(0.6, bb.perPlayerRate(BossType.INTRO), 1e-9);
        assertEquals(0.4, bb.perPlayerRate(BossType.RAID), 1e-9);
        assertEquals(360, bb.timeLimitSeconds(BossType.INTRO));
        assertEquals(3, bb.weeklyLimit(BossType.SEA));
        assertEquals(3000, bb.clearGold(BossType.RAID));
        assertEquals(30, bb.telegraphTicks(BossType.INTRO));
        assertEquals(2, bb.anchorsMin(BossType.RAID));
    }

    @Test
    void smallPartiesReelHarder() {
        BossBalance bb = new BossBalance(Balance.of(Map.of()));
        assertEquals(2.5, bb.anchorReelPartyMult(1), 1e-9);
        assertEquals(1.5, bb.anchorReelPartyMult(2), 1e-9);
        assertEquals(1.0, bb.anchorReelPartyMult(3), 1e-9);
        assertEquals(1.0, bb.anchorReelPartyMult(0), 1e-9);
        BossBalance tuned =
                new BossBalance(Balance.of(Map.of("boss.anchor.reel_party_mult.solo", "4.0")));
        assertEquals(4.0, tuned.anchorReelPartyMult(1), 1e-9);
    }
}
