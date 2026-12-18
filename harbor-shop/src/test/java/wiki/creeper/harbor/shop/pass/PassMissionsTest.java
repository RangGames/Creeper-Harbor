package wiki.creeper.harbor.shop.pass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.shop.pass.PassMissions.Goal;

class PassMissionsTest {
    private static HarborTime day(int offset) {
        LocalDate monday = LocalDate.of(2026, 12, 14);
        var zone = HarborTime.DEFAULT_ZONE;
        return new HarborTime(
                Clock.fixed(monday.plusDays(offset).atStartOfDay(zone).toInstant(), zone),
                LocalTime.MIDNIGHT,
                DayOfWeek.MONDAY,
                monday);
    }

    @Test
    void noAcceptanceAndOneCatchCanCompleteSeveralMissions() {
        var start = PassMissions.EMPTY.current(day(0));
        var first = start.caught(true);
        assertEquals(List.of(Goal.FIRST), first.completedSince(start));
        var next = first;
        for (int i = 0; i < 8; i++) next = next.caught(false);
        var last = next.caught(true);
        assertEquals(List.of(Goal.HAUL, Goal.FIND), last.completedSince(next));
        assertEquals(10, last.weeklyFish());
        assertEquals(2, last.weeklyUncommon());
        assertEquals(1, last.days());
        assertTrue(last.caught(true).completedSince(last).isEmpty());
    }

    @Test
    void resetWithoutOpeningOrRelogging() {
        var m = PassMissions.EMPTY;
        int daily = 0, weekly = 0;
        for (int d = 0; d < 7; d++) {
            m = m.current(day(d));
            assertEquals(0, m.dailyFish());
            for (int n = 0; n < 20; n++) {
                var next = m.caught(true);
                for (var goal : next.completedSince(m)) {
                    if (goal.weekly()) weekly++;
                    else daily++;
                }
                m = next;
            }
        }
        assertEquals(21, daily);
        assertEquals(3, weekly);
        assertEquals(m, m.caught(true));
        var reset = m.current(day(7));
        for (var goal : Goal.values()) assertEquals(0, goal.count(reset));
        assertEquals(m.revision() + 1, reset.caught(false).revision());
        assertEquals(1, reset.caught(false).days());
    }
}
