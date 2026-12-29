package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HazardFrameTest {
    @Test
    void portAndStarboardFollowTheInitialHeading() {
        for (int yaw = -360; yaw <= 360; yaw += 15)
            for (int event = 1; event <= 2; event++) {
                var f = HazardFrame.at(event, yaw, 60, 60);
                var end = HazardFrame.at(event, yaw, 0, 60);
                double d = Math.toRadians(yaw);
                assertEquals(
                        event == 1 ? 7.4 : -7.4, -f.x() * Math.cos(d) - f.z() * Math.sin(d), 1e-6);
                assertTrue(Math.hypot(f.x(), f.z()) > Math.hypot(end.x(), end.z()));
                assertTrue(f.strength() < end.strength());
                assertEquals(end, HazardFrame.at(event, yaw, -90, 60));
                assertEquals(event == 1 ? 14 : 15, f.kind());
            }
    }
}
