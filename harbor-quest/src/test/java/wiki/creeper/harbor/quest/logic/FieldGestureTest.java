package wiki.creeper.harbor.quest.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.quest.logic.FieldGesture.Signal;

class FieldGestureTest {
    @Test
    void lookingRequiresUninterruptedCrouchAndDownwardGaze() {
        var gesture = new FieldGesture();
        assertEquals(Signal.IDLE, gesture.sample("gesture/look", false, true, 0));
        for (int i = 2; i <= 28; i += 2)
            assertEquals(Signal.LOOK, gesture.sample("gesture/look", true, true, i));
        assertEquals(Signal.IDLE, gesture.sample("gesture/look", true, false, 30));
        assertEquals(0, gesture.value());
        for (int i = 32; i <= 58; i += 2)
            assertEquals(Signal.LOOK, gesture.sample("gesture/look", true, true, i));
        assertEquals(Signal.DONE, gesture.sample("gesture/look", true, true, 60));
    }

    @Test
    void fitChecksBothEdgesAndRepeatsAfterMissedWindow() {
        for (int end : new int[] {22, 24, 48, 50, 88}) {
            var gesture = new FieldGesture();
            for (int i = 2; i <= end; i += 2) {
                var signal = gesture.sample("gesture/fit", true, false, i);
                if (i == 22) assertEquals(Signal.HOLD, signal);
                if (i == 24 || i == 48 || i == 88) assertEquals(Signal.RELEASE, signal);
                if (i == 50) assertEquals(Signal.RETRY, signal);
            }
            assertEquals(
                    end == 22 || end == 50 ? Signal.IDLE : Signal.DONE,
                    gesture.sample("gesture/fit", false, false, end + 2));
            assertEquals(Signal.IDLE, gesture.sample("gesture/fit", false, false, end + 4));
        }
    }

    @Test
    void oneSwingCannotCountTwiceAndOldTapsExpire() {
        var gesture = new FieldGesture();
        assertEquals(Signal.TAP, gesture.tap(0));
        assertEquals(Signal.TAP, gesture.tap(2));
        assertEquals(1, gesture.value());
        assertEquals(Signal.TAP, gesture.tap(4));
        assertEquals(Signal.TAP, gesture.sample("gesture/tap", false, false, 84));
        assertEquals(Signal.IDLE, gesture.sample("gesture/tap", false, false, 86));
        assertEquals(Signal.TAP, gesture.tap(88));
        assertEquals(Signal.TAP, gesture.tap(92));
        assertEquals(Signal.DONE, gesture.tap(96));
    }
}
