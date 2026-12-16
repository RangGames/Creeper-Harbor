package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class CrabMotionTest {
    @Test
    void defaultOnlyPursuesAnAttacker() {
        var settings = CrabMotion.Settings.read(Balance.of(Map.of()));
        assertFalse(settings.behavior().targets(false));
        assertTrue(settings.behavior().targets(true));
        assertTrue(settings.walk() < settings.chase());
    }

    @Test
    void peacefulNeverAttacksAndAggressiveCanInitiate() {
        var peaceful =
                CrabMotion.Settings.read(Balance.of(Map.of("rpg.crab_behavior", "peaceful")));
        var aggressive =
                CrabMotion.Settings.read(Balance.of(Map.of("rpg.crab_behavior", "aggressive")));
        assertFalse(peaceful.behavior().targets(true));
        assertFalse(peaceful.behavior().targets(false));
        assertTrue(aggressive.behavior().targets(false));
        assertTrue(aggressive.behavior().targets(true));
    }

    @Test
    void waitsForClawClosureAtDifferentSamplingRates() {
        assertFalse(CrabMotion.pinchClosed(6, 16));
        assertTrue(CrabMotion.pinchClosed(7, 16));
        assertFalse(CrabMotion.pinchClosed(3, 9));
        assertTrue(CrabMotion.pinchClosed(4, 9));
    }

    @Test
    void facesTargetAcrossYawBoundary() {
        assertEquals(2.0, CrabMotion.delta(179, -179));
        assertEquals(-2.0, CrabMotion.delta(-179, 179));
    }
}
