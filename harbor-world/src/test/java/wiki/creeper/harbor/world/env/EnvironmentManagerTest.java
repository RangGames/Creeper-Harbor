package wiki.creeper.harbor.world.env;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EnvironmentManagerTest {
    @Test
    void oxygenIsFullOnEntryAndUsesThePlayersAirCapacity() {
        assertEquals(300, EnvironmentManager.airTicks(-1, 120, 300));
        assertEquals(300, EnvironmentManager.airTicks(121, 120, 300));
        assertEquals(150, EnvironmentManager.airTicks(60, 120, 300));
        assertEquals(400, EnvironmentManager.airTicks(60, 90, 600));
        assertEquals(1, EnvironmentManager.airTicks(0.25, 120, 300));
    }

    @Test
    void vanillaAirDoesNotRunOutBeforeTheDivingGauge() {
        for (int drain : new int[] {1, 2}) {
            int air = 300;
            for (int tick = 1; tick <= 2400; tick++) {
                int seconds = Math.max(0, 120 - (tick / 20) * drain);
                int next = EnvironmentManager.airTicks(seconds, 120, 300);
                assertTrue(next >= 0 && next <= air);
                assertEquals(seconds == 0, next == 0);
                if (tick == 320) assertTrue(next > 0);
                air = next;
            }
        }
    }
}
