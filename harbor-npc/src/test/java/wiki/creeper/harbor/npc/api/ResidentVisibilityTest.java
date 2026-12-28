package wiki.creeper.harbor.npc.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.RegionId;

final class ResidentVisibilityTest {
    @Test
    void followsTheCurrentRegionAndSeasonWithoutCachingTheResident() {
        var harbor = RegionId.parse("region/harbor");
        var coral = RegionId.parse("region/coral_isles");
        var visits = new HashSet<RegionId>();
        visits.add(harbor);
        assertTrue(ResidentVisibility.discovered(Optional.of(harbor), visits::contains));
        assertFalse(ResidentVisibility.discovered(Optional.of(coral), visits::contains));
        visits.add(coral);
        assertTrue(ResidentVisibility.discovered(Optional.of(coral), visits::contains));
        visits.clear();
        assertFalse(ResidentVisibility.discovered(Optional.of(coral), visits::contains));
    }

    @Test
    void destinationsOutsideTheSeaRegionsRemainAvailable() {
        assertTrue(ResidentVisibility.discovered(Optional.empty(), ignored -> false));
    }
}
