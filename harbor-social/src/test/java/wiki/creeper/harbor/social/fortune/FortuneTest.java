package wiki.creeper.harbor.social.fortune;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;

class FortuneTest {
    private static final FortuneBalance BAL = FortuneBalance.of(Balance.of(Map.of()));

    @Test
    void publishedSeasonOneFishCanBeTargets() {
        assertTrue(FortuneRoll.eligible(fish(Grade.COMMON, List.of())));
        assertFalse(FortuneRoll.eligible(fish(Grade.EPIC, List.of())));
        assertFalse(FortuneRoll.eligible(fish(Grade.COMMON, List.of("night"))));
    }

    @Test
    void aDailyTargetLivesAtTheLuckyPlace() {
        var fish = List.of(fish(Grade.COMMON, List.of()), fish(Grade.UNCOMMON, List.of(), "swamp"));
        UUID id = new UUID(0, 1);
        var day = LocalDate.of(2026, 12, 17);
        var initial = FortuneRoll.target(fish, Set.of(), null, id, day);
        assertEquals("harbor:region/harbor", initial.region());
        assertEquals(List.of("harbor:fish/harbor_mackerel"), initial.candidates());
        var repair = FortuneRoll.target(fish, Set.of(), "harbor:region/swamp", id, day);
        assertEquals(List.of("harbor:fish/swamp_mackerel"), repair.candidates());
    }

    private static FishDef fish(Grade grade, List<String> time) {
        return fish(grade, time, "harbor");
    }

    private static FishDef fish(Grade grade, List<String> time, String region) {
        return new FishDef(
                FishId.parse("fish/" + region + "_mackerel"),
                1,
                "mackerel",
                List.of(),
                grade,
                RegionId.parse("region/" + region),
                List.of(),
                time,
                List.of(),
                List.of(),
                List.of(),
                0,
                null,
                25,
                45,
                5,
                100,
                false,
                "harbor:fish/harbor_mackerel",
                1);
    }

    @Test
    void bonusesMatchTheCardAndRespectTheGrade() {
        assertEquals("4.5", BAL.bonus("craft", 1.5).orElseThrow().percent());
        assertEquals("tension_safe_zone", BAL.bonus("craft", 1).orElseThrow().stat());
        assertEquals("uncaught_weight", BAL.bonus("adventure", 1).orElseThrow().stat());
        assertEquals("20", BAL.bonus("adventure", 2).orElseThrow().percent());
        for (String field : FortuneRules.FIELD_IDS) assertTrue(BAL.bonus(field, 0).isEmpty());
        assertTrue(BAL.bonus("bond", 1).isEmpty());
    }

    @Test
    void charmMilestonesRepeat() {
        assertEquals(1, BAL.untilCharm(6));
        assertEquals(7, BAL.untilCharm(7));
        assertEquals(1, BAL.untilCharm(13));
        assertEquals(
                0,
                FortuneBalance.of(Balance.of(Map.of("fortune.stamp.charm_every", "0")))
                        .untilCharm(7));
    }

    @Test
    void eveningDrawsAndBadLuckRecovery() {
        var card = new FortuneRules.Card("test", "minecraft:paper", "");
        var grade = new FortuneRules.Grade("bad", "bad", "#ffffff", 1, 0, card, List.of());
        var rules =
                new FortuneRules(
                        List.of(grade),
                        List.of(),
                        card,
                        "",
                        List.of(),
                        List.of(),
                        List.of(new FortuneRules.Mission("talk", "talk", 3)));
        for (int h = 0; h < 24; h++) {
            var f =
                    FortuneRoll.roll(
                            rules,
                            new UUID(0, h),
                            LocalDate.of(2026, 12, 17),
                            List.of("fish/a"),
                            List.of("region/harbor"),
                            FortuneRoll.firstHour(9, h),
                            23,
                            10);
            assertTrue(f.hour() >= Math.max(h, 9) && f.hour() <= 23);
            assertTrue(f.missionOpen());
            assertEquals("good", f.withProgress(3, true).effectiveGrade());
            var protectedDraw = FortuneRoll.charmed(f);
            assertTrue(protectedDraw.charmUsed());
            assertFalse(protectedDraw.missionOpen());
            assertEquals("small", protectedDraw.effectiveGrade());
            assertEquals(f.fish(), protectedDraw.fish());
        }
    }
}
