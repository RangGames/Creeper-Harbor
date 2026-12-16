package wiki.creeper.harbor.core.rig;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RigId;

class RigSettingsTest {
    @Test
    void fullRatePreservesEveryTickOnlyForSelectedRigs() {
        var settings =
                RigSettings.from(
                        Balance.of(
                                Map.of(
                                        "rig.fps",
                                        "10",
                                        "rig.full_rate.harbor:rig/fish/red_crab",
                                        "true")));
        var crab = settings.bakeFor(RigId.parse("rig/fish/red_crab"));
        assertEquals(1, crab.ticksPerFrame());
        assertEquals(0.0, crab.tolerance().rotationDeg());
        assertEquals(2, settings.bakeFor(RigId.parse("rig/fish/blue_crab")).ticksPerFrame());
    }
}
