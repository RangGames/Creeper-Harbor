package wiki.creeper.harbor.common.rig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class CourierTest {
    @Test
    void bottleTracksTheBillUntilHandoffAndOnDeparture() throws IOException {
        String source = Files.readString(Path.of("../content/rigs/social_courier.yml"));
        RigDef rig = RigDefTest.parseOk(source.strip().substring(2).replace("\n  ", "\n"));
        assertEquals("bill", rig.bones().get(9).name());
        assertEquals("bottle", rig.bones().get(10).name());
        for (String name : List.of("send", "receive")) {
            var clip = rig.animation(name).orElseThrow();
            assertEquals(116, clip.length());
            assertTrue(RigSampler.pose(rig, clip, 0)[0].scale().x() < 0.001);
            assertTrue(RigSampler.pose(rig, clip, 116)[0].scale().x() < 0.001);
            assertTrue(
                    RigSampler.pose(rig, clip, 0)[0]
                                    .translation()
                                    .distance(RigSampler.pose(rig, clip, 58)[0].translation())
                            > 6);
            assertEquals(1.0, RigSampler.pose(rig, clip, 70)[0].scale().x());
            boolean send = name.equals("send");
            for (int tick = 0; tick <= 116; tick++) {
                var pose = RigSampler.pose(rig, clip, tick);
                if (send ? tick >= 70 : tick <= 70) {
                    Vec3 grip = pose[9].apply(new Vec3(0, (5.1 - 6.97) / 16, (8.1 - 3) / 16));
                    assertTrue(grip.distance(pose[10].translation()) < 0.001);
                    assertEquals(pose[0].scale().x(), pose[10].scale().x(), 0.00001);
                }
            }
            assertTrue(RigSampler.pose(rig, clip, send ? 0 : 116)[10].scale().x() < 0.001);
        }
    }
}
