package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;

class DirectoryScheduleTest {
    private static final long START = 1_000_000L;
    private static final long INTERVAL = 300_000L;

    @Test
    void delayedBackendKeepsSeeingOtherServersAcrossPublicationBoundaries() {
        var schedule = new DirectorySchedule();
        Balance config = Balance.of(Map.of("command_relay.main_servers", "play"));
        // Six thousand local ticks used to take 333 seconds. Sample just before a remote publish.
        long observed = START - INTERVAL + 1;
        long current = observed;
        int reads = 0;
        int writes = 0;
        for (long elapsed = 0; elapsed < 4 * INTERVAL; elapsed += 1110) {
            long now = START + elapsed;
            if (now - current >= INTERVAL) current += INTERVAL;
            if (schedule.publishDue(now, INTERVAL)) {
                schedule.published(now);
                writes++;
            }
            if (schedule.begin(now, INTERVAL)) {
                observed = current;
                schedule.finish(now, true);
                reads++;
            }
            assertTrue(
                    CommandDirectory.matches(
                            List.of(new CommandDirectory.Source("play", ServerRole.MAIN, observed)),
                            ServerRole.MAIN,
                            config,
                            now));
        }
        assertTrue(reads >= 8);
        assertTrue(writes >= 4);
    }

    @Test
    void requestDuringAReadIsCoalescedAndNeverLost() {
        var schedule = new DirectorySchedule();
        assertTrue(schedule.begin(START, INTERVAL));
        schedule.request();
        schedule.request();
        assertFalse(schedule.begin(START + 7000, INTERVAL));
        schedule.finish(START + 7000, true);
        assertTrue(schedule.begin(START + 7001, INTERVAL));
        schedule.finish(START + 7002, true);
        assertFalse(schedule.begin(START + 7003, INTERVAL));
        assertFalse(schedule.begin(START + 30_000, INTERVAL));
        assertTrue(schedule.begin(START + 7002 + INTERVAL / 2, INTERVAL));
    }

    @Test
    void failedReadsHaveABoundedRetryAndRecoveryDoesNotNeedAnotherHeartbeat() {
        var schedule = new DirectorySchedule();
        assertTrue(schedule.begin(START, INTERVAL));
        schedule.finish(START + 1, false);
        schedule.request();
        assertFalse(schedule.begin(START + 4999, INTERVAL));
        assertTrue(schedule.begin(START + 5000, INTERVAL));
        schedule.finish(START + 5050, false);
        assertTrue(schedule.begin(START + 10_000, INTERVAL));
        schedule.finish(START + 10_001, true);
        assertFalse(schedule.begin(START + 15_000, INTERVAL));
        schedule.request();
        assertTrue(schedule.begin(START + 15_000, INTERVAL));
    }
}
