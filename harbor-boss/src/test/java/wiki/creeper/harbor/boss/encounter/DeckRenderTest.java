package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.DeckMotion;

class DeckRenderTest {
    @Test
    void visualsAlignWithFloorAndRemainInViewAtAllHeadings() {
        for (var render : new DeckRender[] {DeckRender.CENTERED, DeckRender.raid(3)}) {
            int origin = render.offset();
            assertTrue(origin * Math.sqrt(2) < 34);
            assertTrue(origin - render.width() / 2 <= -32);
            assertTrue(origin + render.width() / 2 >= 32);
            for (int angle = 0; angle < 360; angle++) {
                var pose = new DeckMotion.Pose(.3, -15, 8, angle);
                float[] q = pose.quaternion();
                var rotation = new Quaternionf(q[0], q[1], q[2], q[3]);
                for (var x : new double[] {-10.5, .5, 9.5}) {
                    for (var z : new double[] {-19.5, 0, 18.5}) {
                        double[] expected = pose.toWorld(x, -1, z);
                        var actual = render.position(rotation, pose.heave(), x, -1, z);
                        assertEquals(expected[0], actual.x + origin, .00002);
                        assertEquals(expected[1], actual.y, .00002);
                        assertEquals(expected[2], actual.z + origin, .00002);
                    }
                }
            }
        }
    }

    @Test
    void onlyRaidUpdatesAreStaggeredAndNoFrameIsLost() {
        for (int tick = 0; tick < 80; tick++) {
            int updating = 0;
            for (int slot = 0; slot < 4; slot++) {
                var render = DeckRender.raid(slot);
                assertTrue(render.offset() >= 16 && render.offset() < 24);
                if (render.due(tick, 4)) updating++;
                assertTrue(render.due(tick, 1));
                assertEquals(render.due(tick, 7), render.due(tick + 7, 7));
            }
            assertEquals(1, updating);
            assertEquals(tick % 4 == 0, DeckRender.CENTERED.due(tick, 4));
        }
    }
}
