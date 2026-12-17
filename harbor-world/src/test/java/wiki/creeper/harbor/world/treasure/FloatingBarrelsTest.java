package wiki.creeper.harbor.world.treasure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class FloatingBarrelsTest {
    @Test
    void rocksAroundTheWaterlineWithoutMovingAwayFromTheHitbox() {
        float low = 1;
        float high = -1;
        for (int tick = 0; tick < 340; tick += FloatingBarrels.STEP) {
            var pose = FloatingBarrels.pose(tick, 1.1, Math.toRadians(26), 0.12);
            var center =
                    pose.getLeftRotation().transform(new Vector3f(0.5f)).add(pose.getTranslation());
            assertEquals(0, center.x, 1e-5);
            assertEquals(0, center.z, 1e-5);
            assertEquals(0.12 + 0.12 * Math.sin(tick * 2 * Math.PI / 68 + 1.1), center.y, 1e-5);
            float up = pose.getLeftRotation().transform(new Vector3f(0, 1, 0)).y;
            assertTrue(up > 0.8 && up < 0.95);
            low = Math.min(low, center.y);
            high = Math.max(high, center.y);
        }
        assertTrue(high - low > 0.23);
    }
}
