package wiki.creeper.harbor.npc.cutscene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.npc.cutscene.CameraTracking.Action;

class CameraTrackingTest {
    @Test
    void holdUntilAttachmentIsConfirmedAndNeverTimeOutHealthyPlayback() {
        var camera = new CameraTracking();
        assertEquals(Action.ATTACH, camera.next(true, false));
        for (int i = 0; i < 2400; i++) {
            assertEquals(Action.ADVANCE, camera.next(true, true));
        }
    }

    @Test
    void longLossFreezesTheShotThenRefreshesAStaleTarget() {
        var camera = new CameraTracking();
        assertEquals(Action.ADVANCE, camera.next(true, true));
        for (int i = 1; i <= 60; i++) {
            Action expected = i == 10 || i == 40 ? Action.RECENTER : Action.WAIT;
            assertEquals(expected, camera.next(false, true));
        }
        assertEquals(Action.ATTACH, camera.next(true, true));
        assertEquals(Action.ADVANCE, camera.next(true, true));
    }

    @Test
    void permanentLossIsBoundedEvenIfTheServerStillTargetsTheCamera() {
        var camera = new CameraTracking();
        for (int i = 1; i <= 100; i++) {
            Action expected = i == 10 || i == 40 || i == 80 ? Action.RECENTER : Action.WAIT;
            assertEquals(expected, camera.next(false, true));
        }
        assertEquals(Action.TIMEOUT, camera.next(false, true));
    }

    @Test
    void intermittentLossCannotKeepOneViewerInSpectatorForever() {
        var a = new CameraTracking();
        var b = new CameraTracking();
        for (int i = 0; i < 100; i++) {
            assertEquals(Action.WAIT, a.next(false, false));
            assertEquals(Action.ATTACH, a.next(true, false));
            assertEquals(Action.ADVANCE, a.next(true, true));
        }
        assertEquals(Action.TIMEOUT, a.next(false, false));
        assertEquals(Action.WAIT, b.next(false, false));
    }
}
