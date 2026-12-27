package wiki.creeper.harbor.npc.data;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.npc.api.ReputationLogEntry;
import wiki.creeper.harbor.npc.api.ReputationSource;

class ReputationDayTest {
    @Test
    void previousDaysLateCallbackCannotEraseTodaysCap() {
        var today = LocalDate.of(2026, 12, 28);
        var yesterday = today.minusDays(1);
        var source = ReputationSource.RELEASE;
        var now = Instant.parse("2026-12-27T15:00:00Z");
        var data =
                NpcData.empty(yesterday)
                        .withReputation(today, new ReputationLogEntry(source, 10, "new", now), 10)
                        .withReputation(
                                yesterday, new ReputationLogEntry(source, 5, "old", now), 10);
        assertEquals(10, data.repToday(source, today));
        assertEquals(today, data.repDay());
        assertTrue(data.refs().containsAll(java.util.List.of("old", "new")));
        assertEquals(2, data.recent().size());
    }
}
