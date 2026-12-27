package wiki.creeper.harbor.world.ride;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.content.WorldBalance;

class AirshipAltitudeTest {
    private static final RegionId HARBOR = RegionId.parse("region/harbor");
    private static final RegionId CORAL = RegionId.parse("region/coral_isles");

    @Test
    void bothDirectionsClearTheRidgeWithExistingConfigs() {
        WorldBalance balance =
                new WorldBalance(Balance.of(Map.of("world.airship.altitude", "110")));
        assertEquals(130, balance.airshipAltitude(HARBOR, CORAL));
        assertEquals(130, balance.airshipAltitude(CORAL, HARBOR));
        RegionId fjord = RegionId.parse("region/frost_fjord");
        assertEquals(145, balance.airshipAltitude(CORAL, fjord));
        assertEquals(145, balance.airshipAltitude(fjord, CORAL));
        assertEquals(145, balance.airshipAltitude(HARBOR, CORAL, "npc/aircrew"));
        assertEquals(110, balance.airshipAltitude(HARBOR, RegionId.parse("region/swamp")));
    }

    @Test
    void respectsHigherGeneralOrRouteAltitude() {
        WorldBalance higher = new WorldBalance(Balance.of(Map.of("world.airship.altitude", "150")));
        assertEquals(150, higher.airshipAltitude(CORAL, HARBOR));
        WorldBalance route =
                new WorldBalance(Balance.of(Map.of("world.airship.harbor_coral_altitude", "140")));
        assertEquals(140, route.airshipAltitude(HARBOR, CORAL));
    }
}
