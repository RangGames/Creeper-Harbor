package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.jobs.api.CapstoneState;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.data.JobsData;

class CapstoneWeekTest {
    private static final JobLineDef.Capstone DEAL =
            new JobLineDef.Capstone(SkillId.parse("skill/capstone/big_deal"), null, 0, 0, 1, 0);

    private static HarborTime time(String instant, int hour) {
        return new HarborTime(
                Clock.fixed(Instant.parse(instant), HarborTime.DEFAULT_ZONE),
                LocalTime.of(hour, 0),
                DayOfWeek.MONDAY,
                LocalDate.of(2027, 5, 3));
    }

    @Test
    void preseasonUseSurvivesResetsUntilTheConfiguredWeeklyBoundary() {
        var before = time("2026-12-27T20:59:59.999Z", 6);
        var after = time("2026-12-27T21:00:00Z", 6);
        assertEquals(0, before.seasonWeek());
        assertEquals(0, after.seasonWeek());
        int first = CapstoneState.weekKey(before);
        int second = CapstoneState.weekKey(after);
        assertTrue(first < 0 && second < 0);
        assertNotEquals(first, second);
        assertEquals(first, CapstoneState.weekKey(time("2026-12-20T21:00:00Z", 6)));
        assertEquals(second, CapstoneState.weekKey(time("2027-01-01T00:00:00Z", 6)));
        var sold =
                CapstoneService.nextUse(
                        JobsData.EMPTY, before.now().toInstant(), first, true, false);
        var reset = sold.withCapstoneCleared();
        assertEquals(0, CapstoneService.weeklyLeft(reset, DEAL, first));
        assertEquals(1, CapstoneService.weeklyLeft(reset, DEAL, second));
        var again = CapstoneService.nextUse(reset, after.now().toInstant(), second, true, false);
        assertEquals(1, again.capstoneWeekUses());
        assertEquals(0, CapstoneService.weeklyLeft(again, DEAL, second));
    }

    @Test
    void officialWeeksRetainTheirKeysAndReferences() {
        var player = UUID.randomUUID();
        var before = time("2027-05-02T14:59:59.999Z", 0);
        int last = CapstoneState.weekKey(before);
        assertTrue(last < 0);
        assertEquals(1, CapstoneState.weekKey(time("2027-05-02T15:00:00Z", 0)));
        assertEquals(2, CapstoneState.weekKey(time("2027-05-09T15:00:00Z", 0)));
        assertEquals("bigdeal:" + player + ":1:0", CapstoneState.bigDealRef(player, 1, 0));
        assertEquals("bigdeal:" + player + ":1:1", CapstoneState.bigDealRef(player, 1, 1));
        assertNotEquals(
                CapstoneState.bigDealRef(player, 1, last), CapstoneState.bigDealRef(player, 1, 0));
        assertTrue(CapstoneState.bigDealRef(player, 1, last).length() <= 64);
        var sold = JobsData.EMPTY.withCapstoneUse(before.now().toInstant(), last, 1);
        assertEquals(1, CapstoneService.weeklyLeft(sold, DEAL, 1));
    }
}
