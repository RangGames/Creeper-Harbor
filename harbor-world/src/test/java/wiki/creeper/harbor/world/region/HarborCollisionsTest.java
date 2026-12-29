package wiki.creeper.harbor.world.region;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.RegionId;

class HarborCollisionsTest {
    @Test
    void townAndLighthouseOnly() {
        var harbor = RegionId.parse("region/harbor");
        assertTrue(HarborCollisions.protectedArea(harbor, List.of()));
        assertTrue(HarborCollisions.protectedArea(harbor, List.of("lighthouse")));
        assertFalse(HarborCollisions.protectedArea(harbor, List.of("calm_bay")));
        assertFalse(HarborCollisions.protectedArea(harbor, List.of("open_sea")));
        assertFalse(HarborCollisions.protectedArea(RegionId.parse("region/swamp"), List.of()));
    }
}
