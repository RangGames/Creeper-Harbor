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
            assertEquals(96, clip.length());
            boolean send = name.equals("send");
            for (int tick = 0; tick <= 96; tick++) {
                var pose = RigSampler.pose(rig, clip, tick);
                if (send ? tick >= 44 : tick <= 44) {
                    Vec3 grip = pose[9].apply(new Vec3(0, (5.1 - 6.97) / 16, (8.1 - 3) / 16));
                    assertTrue(grip.distance(pose[10].translation()) < 0.001);
                    assertEquals(1.0, pose[10].scale().x());
                }
            }
            assertTrue(RigSampler.pose(rig, clip, send ? 0 : 96)[10].scale().x() < 0.001);
        }
    }
}
