package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.rig.Vec3;

class CameraFlightTest {
    // The positions of the raid intro before the camera moves with the ship.
    private static final CameraFlight.Pose FROM =
            new CameraFlight.Pose(new Vec3(-14, 64, -16), 179, -10);
    private static final CameraFlight.Pose TO =
            new CameraFlight.Pose(new Vec3(-3, 70, 5), -179, 25);

    @Test
    void raidIntroPreservesTimingAndBreaksUpTheLongTeleport() {
        CameraFlight flight = new CameraFlight(FROM, TO, 100, 80);
        CameraFlight.Pose previous = FROM;
        int sent = 0;
        for (int now = 100; now < 180; now++) {
            assertFalse(flight.expired(now));
            var segment = flight.advance(now);
            if (segment == null) continue;
            assertEquals(102 + sent, now);
            assertTrue(segment.ticks() > 0 && segment.ticks() <= 3);
            var next = segment.target();
            assertTrue(previous.position().distance(next.position()) < 1.3);
            assertTrue(next.yaw() >= previous.yaw() && next.yaw() <= 181);
            sent += segment.ticks();
            assertEquals(Vec3.lerp(FROM.position(), TO.position(), sent / 59.0), next.position());
            assertNull(flight.advance(now));
            previous = next;
        }
        assertEquals(59, sent);
        assertEquals(TO.position(), previous.position());
        assertEquals(181f, previous.yaw());
        assertEquals(TO.pitch(), previous.pitch());
        assertTrue(flight.expired(180));
        assertNull(flight.advance(180));
    }

    @Test
    void reverseCrossingUsesTheShortArcAndReleaseStopsFurtherMovement() {
        CameraFlight flight = new CameraFlight(TO, FROM, 0, 40);
        assertNull(flight.advance(1));
        var first = Objects.requireNonNull(flight.advance(2));
        assertTrue(first.target().yaw() < -179 && first.target().yaw() > -180);
        flight.cancel();
        assertTrue(flight.expired(3));
        assertNull(flight.advance(5));
        assertNull(flight.advance(20));
    }

    @Test
    void briefShotsExpireWithoutLateStepsAndTugIsStationary() {
        CameraFlight brief = new CameraFlight(FROM, TO, 0, 2);
        assertNull(brief.advance(1));
        assertTrue(brief.expired(2));
        assertNull(brief.advance(2));
        CameraFlight lastTick = new CameraFlight(FROM, TO, 0, 3);
        var step = Objects.requireNonNull(lastTick.advance(2));
        assertEquals(1, step.ticks());
        assertEquals(TO.position(), step.target().position());
        assertNull(lastTick.advance(3));
        CameraFlight hold = new CameraFlight(FROM, FROM, 1, 0);
        assertFalse(hold.expired(5000));
        assertNull(hold.advance(5000));
        hold.cancel();
        assertTrue(hold.expired(5000));
    }
}
