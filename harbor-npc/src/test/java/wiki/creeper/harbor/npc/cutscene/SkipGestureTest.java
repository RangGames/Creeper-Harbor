package wiki.creeper.harbor.npc.cutscene;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SkipGestureTest {
    @Test
    void heldKeyDoesNotCountAndWindowIncludesLastTick() {
        SkipGesture gesture = new SkipGesture(true);
        assertFalse(gesture.update(true, 0, 10));
        assertFalse(gesture.update(false, 1, 10));
        assertFalse(gesture.update(true, 2, 10));
        assertFalse(gesture.update(true, 3, 10));
        assertFalse(gesture.update(false, 4, 10));
        assertTrue(gesture.update(true, 12, 10));
    }

    @Test
    void lateSecondPressStartsAnotherWindow() {
        SkipGesture gesture = new SkipGesture(false);
        assertFalse(gesture.update(true, 0, 10));
        assertFalse(gesture.update(false, 1, 10));
        assertFalse(gesture.update(true, 11, 10));
        assertFalse(gesture.update(false, 12, 10));
        assertTrue(gesture.update(true, 13, 10));
    }
}
