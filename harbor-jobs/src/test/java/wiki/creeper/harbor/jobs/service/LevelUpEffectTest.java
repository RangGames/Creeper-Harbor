package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.fx.FxShared;

class LevelUpEffectTest {
    @Test
    void groundRingMatchesApprovedShader() {
        var feet = new Location(null, 10, 64, 10);
        var wave = JobAdvancement.levelRing(feet);
        assertEquals(FxShared.K_SHOCK, wave.kind());
        assertEquals(3, wave.style());
        assertEquals(3.0, wave.size());
        assertEquals(24, wave.ticks());
        assertEquals(0x307890, wave.rgb());
        assertSame(feet, wave.at());
    }

    @Test
    void onlyFinalNonQuestLevelPlaysEffects() {
        var next = new JobProgression.Progress(12, 0, 0);
        for (int level = 10; level <= 12; level++) {
            assertEquals(level == 12, next.celebrate(level, false));
            assertFalse(next.celebrate(level, true));
        }
    }
}
