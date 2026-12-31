package wiki.creeper.harbor.fishing.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.FishHook;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.fishing.api.SessionState;

class MissedBiteTest {
    private final List<FishHook> removed = new ArrayList<>();

    // The test proxy implements identity equality. Calling equals here would recurse.
    @SuppressWarnings("ReferenceEquality")
    private FishHook bobber() {
        return (FishHook)
                Proxy.newProxyInstance(
                        FishHook.class.getClassLoader(),
                        new Class<?>[] {FishHook.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "equals" -> proxy == args[0];
                                    case "remove" -> {
                                        removed.add((FishHook) proxy);
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method.getName());
                                });
    }

    @Test
    void aMissRetractsExactlyOnceAndCannotRetractTheNextCast() {
        var s = new FishingSession();
        var first = bobber();
        s.hook = first;
        s.state = SessionState.BITE;
        assertTrue(s.removeMissedHook(first));
        assertFalse(s.removeMissedHook(first));
        s.clearCast();
        var second = bobber();
        s.hook = second;
        s.state = SessionState.BITE;
        assertFalse(s.removeMissedHook(first));
        assertSame(second, s.hook);
        assertEquals(1, removed.size());
        assertSame(first, removed.getFirst());
        assertTrue(s.removeMissedHook(second));
        assertSame(second, removed.getLast());
    }

    @Test
    void practiceKeepsTheHookForLateReelIn() {
        var s = new FishingSession();
        var hook = bobber();
        s.hook = hook;
        s.state = SessionState.BITE;
        s.lesson = new FirstFishing();
        assertFalse(s.removeMissedHook(hook));
        assertSame(hook, s.hook);
        assertEquals(SessionState.BITE, s.state);
        assertTrue(removed.isEmpty());
    }

    @Test
    void unrelatedStatesAreIgnored() {
        var s = new FishingSession();
        var hook = bobber();
        s.hook = hook;
        for (var state : SessionState.values()) {
            if (state == SessionState.BITE) continue;
            s.state = state;
            assertFalse(s.removeMissedHook(hook));
            assertSame(hook, s.hook);
        }
        assertTrue(removed.isEmpty());
    }
}
