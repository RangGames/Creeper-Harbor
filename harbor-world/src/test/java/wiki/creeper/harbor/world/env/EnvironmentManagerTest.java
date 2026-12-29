package wiki.creeper.harbor.world.env;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;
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

    @Test
    void exhaustedDiversCannotPassivelyHealThroughDrowning() {
        for (GameMode mode : new GameMode[] {GameMode.SURVIVAL, GameMode.ADVENTURE}) {
            for (RegainReason reason :
                    new RegainReason[] {RegainReason.REGEN, RegainReason.SATIATED}) {
                for (int air = -20; air <= 0; air++) {
                    assertTrue(
                            EnvironmentManager.blocksRecovery(
                                    reason, Difficulty.PEACEFUL, mode, air, true));
                }
                assertFalse(
                        EnvironmentManager.blocksRecovery(
                                reason, Difficulty.PEACEFUL, mode, 1, true));
                assertFalse(
                        EnvironmentManager.blocksRecovery(
                                reason, Difficulty.PEACEFUL, mode, -1, false));
            }
        }
    }

    @Test
    void otherDifficultiesModesAndHealingSourcesRemainUnchanged() {
        for (Difficulty d : Difficulty.values()) {
            for (GameMode mode : GameMode.values()) {
                for (RegainReason reason : RegainReason.values()) {
                    if (d == Difficulty.PEACEFUL
                            && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE)
                            && (reason == RegainReason.REGEN || reason == RegainReason.SATIATED))
                        continue;
                    assertFalse(EnvironmentManager.blocksRecovery(reason, d, mode, 0, true));
                }
            }
        }
    }
}
