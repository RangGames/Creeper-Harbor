package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.rig.Quat;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.common.rig.Vec3;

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

    @Test
    void visibleTargetsStayInPursuitOutsideSpawnCircle() {
        int memory = 200;
        for (int tick = 0; tick < 1200; tick += CrabMotion.PERIOD) {
            memory = CrabMotion.memoryLeft(memory, 200, true);
        }
        assertEquals(200, memory);
        assertTrue(CrabMotion.withinLeash(20 * 20));
        assertTrue(CrabMotion.withinLeash(32 * 32));
        assertFalse(CrabMotion.withinLeash(33 * 33));
        for (int i = 0; i < 100; i++) memory = CrabMotion.memoryLeft(memory, 200, false);
        assertEquals(0, memory);
        assertEquals(200, CrabMotion.memoryLeft(2, 200, true));
    }

    @Test
    void sidewaysClawTracksMovingTargetInEveryQuadrant() {
        var bone =
                new RigDef.Bone(
                        "left_claw", -1, new Vec3(.75, 0, .1875), Vec3.ZERO, Vec3.ONE, null, null);
        var model =
                new RigDef(
                        RigId.parse("rig/test/crab"),
                        1,
                        true,
                        1,
                        1,
                        List.of(bone),
                        Map.of(
                                "pinch",
                                new RigDef.Animation("pinch", 15, RigDef.LoopMode.ONCE, Map.of())),
                        null);
        double offset = CrabMotion.clawOffset(model);
        assertEquals(90, offset, .0001);
        for (int yaw = -180; yaw <= 180; yaw += 5) {
            double aim = CrabMotion.aim(yaw, offset);
            Vec3 contact = Quat.entity(aim + 180, 0).rotate(new Vec3(.75, 0, 0));
            assertEquals(
                    0, CrabMotion.delta(yaw, CrabMotion.bearing(contact.x(), contact.z())), .0001);
        }
    }
}
