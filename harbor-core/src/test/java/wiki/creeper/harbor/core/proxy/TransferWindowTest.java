package wiki.creeper.harbor.core.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TransferWindowTest {
    @Test
    void requiresARealLoadAndRecentTicks() {
        var state = new TransferWindow.State(0);
        state.tick(40);
        assertFalse(state.canMove(40));
        state.loaded(41, true);
        assertFalse(state.canMove(42));
        state.loaded(50, false);
        state.tick(55);
        assertFalse(state.canMove(59));
        assertTrue(state.canMove(60));
        assertFalse(state.canMove(99));
    }

    @Test
    void fallbackStillNeedsClientResponse() {
        var state = new TransferWindow.State(0);
        state.loaded(60, true);
        assertFalse(state.canMove(200));
        state.tick(201);
        assertTrue(state.canMove(201));
    }

    @Test
    void updateAndTravelAreSerialized() {
        var state = new TransferWindow.State(0);
        state.loaded(10, false);
        state.tick(40);
        assertFalse(state.canRefresh(40));
        state.moving(40);
        state.tick(201);
        assertFalse(state.canRefresh(201));
        state.tick(300);
        assertTrue(state.canRefresh(300));
        state.refresh(300);
        assertFalse(state.canMove(300));
        assertFalse(state.canRefresh(300));
        state.finished();
        assertTrue(state.canMove(300));
    }

    @Test
    void stalledRefreshCannotLockPlayerForever() {
        var state = new TransferWindow.State(0);
        state.refresh(240);
        state.tick(1440);
        assertTrue(state.canMove(1440));
    }

    @Test
    void onlyTheMatchingAbortReleasesAnImmediateRetry() {
        var state = new TransferWindow.State(0);
        state.loaded(10, false);
        state.tick(300);
        state.moving(300);
        state.preparing("first");
        assertTrue(state.inFlight(301));
        state.aborted("other");
        assertFalse(state.canMove(302));
        state.aborted("first");
        assertTrue(state.canMove(303));
        assertFalse(state.canRefresh(303));
        state.moving(304);
        state.aborted("first");
        assertFalse(state.canMove(305));
        state.preparing("second");
        state.aborted("first");
        assertFalse(state.canMove(306));
        state.aborted("second");
        assertTrue(state.canMove(307));
        assertFalse(state.canMove(320));
        state.tick(321);
        state.refresh(321);
        assertFalse(state.canMove(321));
    }
}
