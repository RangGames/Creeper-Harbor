package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Hook phase crew duty timing (fake clock). */
class HookDutiesTest {

    private static final HookDuties.Rules RULES =
            new HookDuties.Rules(
                    40, 100, 90, 0.25, 0.02, 2, 4.5, 2, 0.04, 40, 140, 50, 0.12, 0.15, 0.04);

    private static HookDuties started() {
        HookDuties d = new HookDuties(RULES);
        d.start(0);
        return d;
    }

    @Test
    void nothingBeforeStart() {
        HookDuties d = new HookDuties(RULES);
        assertFalse(d.snagDue(1000, 1, 1, 0));
        assertFalse(d.pullDue(1000, true, 1, false));
    }

    @Test
    void snagEveryIntervalWithAHelper() {
        HookDuties d = started();
        assertFalse(d.snagDue(99, 1, 1, 0));
        assertTrue(d.snagDue(100, 1, 1, 0));
        assertFalse(d.snagDue(150, 1, 1, 0));
        assertTrue(d.snagDue(200, 1, 1, 0));
    }

    @Test
    void soloAnchorGetsNoSnagsUntilSomeoneCanClear() {
        HookDuties d = started();
        // Solo anchor: no helper, never thrown
        for (long t = 0; t < 1000; t++) {
            assertFalse(d.snagDue(t, 0, 1, 0));
        }
        // A helper shows up: thrown at once, then on the interval
        assertTrue(d.snagDue(1000, 1, 1, 0));
        assertFalse(d.snagDue(1050, 1, 1, 0));
    }

    @Test
    void snagNeedsARaisedLineAndRespectsCap() {
        HookDuties d = started();
        assertFalse(d.snagDue(100, 2, 0, 0));
        // One helper: at most one snag at a time
        assertFalse(d.snagDue(100, 1, 1, 1));
        // Two helpers: up to snag max (2)
        assertTrue(d.snagDue(100, 2, 1, 1));
        assertFalse(d.snagDue(200, 3, 1, 2));
    }

    @Test
    void pullNeedsHelmAndALineAndOnlyOneAtATime() {
        HookDuties d = started();
        assertFalse(d.pullDue(69, true, 1, false));
        assertFalse(d.pullDue(70, false, 1, false));
        assertFalse(d.pullDue(70, true, 0, false));
        assertFalse(d.pullDue(70, true, 1, true));
        assertTrue(d.pullDue(70, true, 1, false));
        assertFalse(d.pullDue(150, true, 1, false));
        assertTrue(d.pullDue(210, true, 1, false));
    }

    @Test
    void harpoonCooldownPerPlayer() {
        HookDuties d = started();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertTrue(d.harpoonReady(a, 10));
        assertFalse(d.harpoonReady(a, 49));
        assertTrue(d.harpoonReady(b, 49));
        assertTrue(d.harpoonReady(a, 50));
    }

    @Test
    void zeroIntervalTurnsADutyOff() {
        HookDuties d =
                new HookDuties(
                        new HookDuties.Rules(
                                40, 0, 90, 0.25, 0.02, 2, 4.5, 2, 0, 40, 0, 50, 0.12, 0.15, 0.04));
        d.start(0);
        assertFalse(d.snagDue(10_000, 3, 1, 0));
        assertFalse(d.pullDue(10_000, true, 1, false));
        assertFalse(d.harpoonReady(UUID.randomUUID(), 10_000));
    }
}
