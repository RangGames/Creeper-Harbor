package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.content.SeaEventFx;

class EventCalendarTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 17);

    @Test
    void fitsAllMonthsIncludingSixWeekMonths() {
        for (int year = 2026; year <= 2032; year++)
            for (int m = 1; m <= 12; m++) {
                var month = YearMonth.of(year, m);
                Set<Integer> slots = new HashSet<>();
                for (int i = 1; i <= month.lengthOfMonth(); i++) {
                    var date = month.atDay(i);
                    int slot = EventCalendar.slot(date);
                    assertTrue(slot >= 0 && slot < 54 && slots.add(slot));
                    assertEquals(date.getDayOfWeek().getValue(), slot % 9);
                }
            }
    }

    @Test
    void respectsHistoryGapsFlagsAndCaps() {
        var def = event(1, 48, 330, EnumSet.allOf(DayOfWeek.class), 3);
        var id = def.id().toString();
        var defs = Map.of(id, def);
        var plan = EventPlanner.plan(def, DAY, ZONE).orElseThrow();
        var now = plan.warnAt();
        var until = DAY.plusDays(10);
        var row =
                new SeaEventRepository.Row(
                        plan.runId(), id, null, now, plan.startAt(), plan.endAt(), "WARN");
        var history =
                new EventCalendar.History(List.of(row), Map.of(id, plan.startAt()), Map.of(id, 1));
        var entries = EventCalendar.schedule(defs, Set.of(id), history, now, until, ZONE);
        assertEquals(3, entries.size());
        assertEquals("WARN", entries.getFirst().state());
        assertEquals(plan.startAt().plus(Duration.ofDays(2)), entries.get(1).start());
        assertEquals(plan.startAt().plus(Duration.ofDays(4)), entries.get(2).start());
        assertEquals(1, EventCalendar.schedule(defs, Set.of(), history, now, until, ZONE).size());
        var overnight =
                new EventCalendar.Entry(
                        def,
                        null,
                        plan.startAt(),
                        DAY.plusDays(2).atStartOfDay(ZONE).toInstant(),
                        "ACTIVE");
        assertTrue(overnight.on(DAY, ZONE));
        assertTrue(overnight.on(DAY.plusDays(1), ZONE));
        assertFalse(overnight.on(DAY.plusDays(2), ZONE));
    }

    @Test
    void lastMinuteAndDowntime() {
        var def = event(1, 20, 30, EnumSet.allOf(DayOfWeek.class), 0);
        var p = EventPlanner.plan(def, DAY, ZONE).orElseThrow();
        assertTrue(EventPlanner.openPlans(def, p.warnAt().minusSeconds(61), ZONE, 60).isEmpty());
        assertEquals(
                List.of(p), EventPlanner.openPlans(def, p.warnAt().minusSeconds(60), ZONE, 60));
        assertEquals(List.of(p), EventPlanner.openPlans(def, p.endAt().minusSeconds(1), ZONE, 60));
        assertTrue(EventPlanner.openPlans(def, p.endAt(), ZONE, 60).isEmpty());
        var row =
                new SeaEventRepository.Row(
                        p.runId(),
                        def.id().toString(),
                        null,
                        p.warnAt(),
                        p.startAt(),
                        p.endAt(),
                        "WARN");
        assertEquals("WARN", SeaEventScheduler.nextState(row, p.startAt().minusSeconds(1)));
        assertEquals("ACTIVE", SeaEventScheduler.nextState(row, p.startAt()));
        assertEquals("CANCELLED", SeaEventScheduler.nextState(row, p.endAt()));
        var active =
                new SeaEventRepository.Row(
                        p.runId(),
                        def.id().toString(),
                        null,
                        p.warnAt(),
                        p.startAt(),
                        p.endAt(),
                        "ACTIVE");
        assertEquals("ACTIVE", SeaEventScheduler.nextState(active, p.endAt().minusSeconds(1)));
        assertEquals("ENDED", SeaEventScheduler.nextState(active, p.endAt()));
    }

    @Test
    void schoolsHaveExactPositionsAndRefreshTokens() {
        var r = RegionId.parse("region/harbor");
        var now = DAY.atStartOfDay(ZONE).toInstant();
        var a =
                new wiki.creeper.harbor.world.api.FishingSpot(
                        "spot:1", r, "sea", -17.5, 64, 63, false, now.plusSeconds(120));
        var b =
                new wiki.creeper.harbor.world.api.FishingSpot(
                        "spot:1", r, "sea", -17.5, 64, 63, false, now.plusSeconds(240));
        var secret =
                new wiki.creeper.harbor.world.api.FishingSpot(
                        "secret", r, "sea", 7, 64, 20, true, java.time.Instant.MAX);
        assertEquals("-17.5", SeaGuide.num(a.x()));
        assertEquals("63", SeaGuide.num(a.z()));
        assertTrue(SeaGuide.visible(a, now));
        assertFalse(SeaGuide.visible(a, a.movesAt()));
        assertFalse(SeaGuide.visible(secret, now));
        assertFalse(SeaReport.token(a).equals(SeaReport.token(b)));
        assertEquals(36.0, a.distanceSquared(-11.5, 63));
        assertEquals(net.kyori.adventure.text.Component.text("폭풍"), SeaGuide.name("<dark_gray>폭풍"));
    }

    private static SeaEventDef event(
            double chance, int gapHours, int duration, Set<DayOfWeek> days, int maxPerSeason) {
        return new SeaEventDef(
                HarborId.parse("event/storm"),
                "폭풍",
                SeaEventType.STORM,
                List.of(RegionId.parse("region/coral_isles"), RegionId.parse("region/ash_trench")),
                "open_sea",
                new SeaEventDef.Window(days, LocalTime.of(18, 0), LocalTime.of(23, 30)),
                chance,
                gapHours,
                duration,
                5,
                null,
                maxPerSeason,
                List.of(),
                List.of(),
                1,
                new SeaEventDef.Storm(1, 5, 0.7, 12, 4),
                null,
                null,
                null,
                SeaEventDef.STORM_LOOP,
                SeaEventFx.defaults(SeaEventType.STORM));
    }
}
