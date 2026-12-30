package wiki.creeper.harbor.fishing.api;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.RegionId;

class CbtWatersTest {
    @Test
    void seasonalBoundary() {
        for (String name : new String[] {"harbor", "swamp", "coral_isles", "lava_lake"})
            assertFalse(CbtWaters.closed(1, RegionId.parse("region/" + name)));
        for (String name : new String[] {"frost_fjord", "ash_trench", "void_sea"}) {
            assertTrue(CbtWaters.closed(1, RegionId.parse("region/" + name)));
            assertFalse(CbtWaters.closed(2, RegionId.parse("region/" + name)));
        }
    }
}
