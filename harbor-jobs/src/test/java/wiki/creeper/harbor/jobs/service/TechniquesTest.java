package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.jobs.api.Practice;
import wiki.creeper.harbor.jobs.content.JobsContent;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.content.Technique;
import wiki.creeper.harbor.jobs.data.PracticeTotals;

class TechniquesTest {
    private static ContentSnapshot snapshot;
    private static final Instant START = Instant.parse("2026-12-01T03:00:01.940Z");

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        JobsContent.TYPES.forEach(loader::register);
        loader.addCheck(Balance.TYPE, JobsContent.CURVE_CHECK);
        snapshot = loader.load(Path.of("../content")).orThrow();
    }

    private static Technique skill(Practice track) {
        return Technique.read(snapshot.single(Balance.TYPE), track);
    }

    @Test
    void advancementRetainsRodAndEnablesExactlyOneSpecialty() {
        assertTrue(Practice.ROD.available(1, Optional.empty()));
        for (JobLine line : JobLine.values()) {
            for (int tier = 1; tier <= 3; tier++) {
                var selected = Practice.specialty(tier, Optional.of(line));
                assertEquals(tier > 1, selected.isPresent());
                for (var track : Practice.values()) {
                    assertEquals(
                            track == Practice.ROD || selected.filter(track::equals).isPresent(),
                            track.available(tier, Optional.of(line)));
                }
            }
        }
        assertTrue(Practice.specialty(3, Optional.empty()).isEmpty());
    }

    @Test
    void cumulativeProgressIsCappedIndependentAndOnlyExtendsFutureActivations() {
        var data = new PracticeTotals(Map.of());
        for (var track : Practice.values()) {
            var spec = skill(track);
            assertEquals(0, data.units(track));
            assertSame(data, data.advance(track, -1, 100));
            int max = spec.goals().getLast();
            var old = TechniqueWindow.start(spec, 0, 2, START);
            int stage = 0;
            for (int goal : spec.goals()) {
                assertEquals(stage, spec.stage(goal - 1));
                stage++;
                assertEquals(stage, spec.stage(goal));
                assertEquals(spec.duration() + stage * spec.step(), spec.durationAt(goal));
            }
            data = data.advance(track, 1, max).advance(track, Integer.MAX_VALUE, max);
            assertEquals(max, data.units(track));
            assertSame(data, data.advance(track, 1, max));
            assertEquals(START.plusSeconds(spec.duration()), old.ends());
            var mastered = TechniqueWindow.start(spec, max, 3, START);
            assertEquals(old.ready(), mastered.ready());
            assertTrue(mastered.ends().isAfter(old.ends()));
            assertFalse(mastered.ends().isAfter(mastered.ready()));
        }
        assertEquals(5, data.totals().size());
    }

    @Test
    void relogCannotResetCooldownOrGiveAnOldSpecialtyToAnotherLine() {
        assertNotEquals(TechniqueWindow.flag(Practice.ROD), TechniqueWindow.flag(Practice.SALE));
        assertEquals(TechniqueWindow.flag(Practice.HELM), TechniqueWindow.flag(Practice.SALE));
        var original = TechniqueWindow.start(skill(Practice.SALE), 60, 3, START);
        var restored = TechniqueWindow.decode(original.encode()).orElseThrow();
        assertEquals(original, restored);
        assertFalse(restored.applies(Practice.HELM, 3, START));
        assertFalse(restored.applies(Practice.SALE, 2, START));
        assertTrue(restored.applies(Practice.SALE, 3, restored.ends().minusMillis(1)));
        assertFalse(restored.applies(Practice.SALE, 3, restored.ends()));
        assertEquals(1, Techniques.seconds(restored.ready().minusMillis(1), restored.ready()));
        assertEquals(0, Techniques.seconds(restored.ready(), restored.ready()));
        for (String bad : List.of("", "BAD,1,1,1", "SALE,2,9,2", "HELM,0,1,2", "SALE,x,1,2")) {
            assertTrue(TechniqueWindow.decode(bad).isEmpty());
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> Technique.read(Balance.of(Map.of()), Practice.ROD));
    }

    @Test
    void gameplayKeysAndPlayerHintsCoverEveryPathAndNode() {
        var messages = snapshot.single(Messages.TYPE);
        check(Practice.ROD, "bite_wait", "tension_safe_zone", "");
        check(Practice.HELM, "boat_speed", "boat_damage", "debuff_damage");
        check(Practice.RARE_CATCH, "uncaught_weight", "pattern_warn", "rare_weight");
        check(Practice.PRODUCTION, "trap_extra_chance", "bait_craft_bonus", "craft_material_save");
        check(Practice.SALE, "sell_price", "bulk_sell_slip", "shop_buy_price");
        for (var track : Practice.values()) {
            var fields = List.of("name", "use", "route", "goal");
            for (var field : fields)
                assertTrue(messages.get(Techniques.key(track, field)).isPresent());
            if (track != Practice.ROD)
                assertTrue(messages.get(Techniques.key(track, "ultimate")).isPresent());
        }
        var nodes = snapshot.all(SkillNode.TYPE).values();
        assertEquals(46, nodes.size());
        for (var node : nodes) {
            String key = "jobs.skill.tip." + node.id().id().name();
            assertTrue(messages.get(key).isPresent(), key);
        }
    }

    private static void check(Practice track, String first, String second, String third) {
        var spec = skill(track);
        var initial =
                spec.effectsAt(2).stream().map(e -> e.stat().key()).collect(Collectors.toSet());
        assertTrue(initial.containsAll(List.of(first, second)));
        assertEquals(2, initial.size());
        assertTrue(spec.mastery().stream().anyMatch(e -> e.stat().key().equals(first)));
        if (!third.isEmpty()) {
            assertFalse(initial.contains(third));
            assertTrue(spec.effectsAt(3).stream().anyMatch(e -> e.stat().key().equals(third)));
        }
    }
}
