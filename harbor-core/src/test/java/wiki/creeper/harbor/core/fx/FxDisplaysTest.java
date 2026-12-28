package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class FxDisplaysTest {
    @Test
    void keepTheBusDuringNormalMovementAndRebindAfterCameraJumps() {
        assertFalse(FxDisplays.needsRebind(0, 0, 0));
        assertFalse(FxDisplays.needsRebind(0.15, -0.3, 0.45));
        assertFalse(FxDisplays.needsRebind(15.99, 0, 0));
        assertTrue(FxDisplays.needsRebind(0, -16, 0));
        assertTrue(FxDisplays.needsRebind(12, 0, -12));
        assertTrue(FxDisplays.needsRebind(-0.5, 6, -418.5));
        assertTrue(FxDisplays.needsRebind(0.5, -6, 418.5));
    }
}
