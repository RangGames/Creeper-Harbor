package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;

class RaftCrewHudTest {
    @Test
    void directionTracksCameraAcrossNorth() {
        assertEquals("↑", RaftCrewHud.direction(0, 1, 0));
        assertEquals("→", RaftCrewHud.direction(-1, 0, 0));
        assertEquals("←", RaftCrewHud.direction(1, 0, 0));
        assertEquals("↓", RaftCrewHud.direction(0, -1, 0));
        assertEquals("↗", RaftCrewHud.direction(-1, 1, 0));
        assertEquals("↙", RaftCrewHud.direction(1, -1, 0));
        assertEquals("↖", RaftCrewHud.direction(1, 1, 0));
        assertEquals("↘", RaftCrewHud.direction(-1, -1, 0));
        assertEquals("↑", RaftCrewHud.direction(1, 0, -90));
        assertEquals("↑", RaftCrewHud.direction(0, -1, -179));
        assertEquals("↑", RaftCrewHud.direction(0, -1, 179));
        assertEquals("→", RaftCrewHud.direction(1, 0, 180));
    }

    @Test
    void downOverridesHealthyColor() {
        assertEquals(BossBar.Color.GREEN, RaftCrewHud.color(1, false));
        assertEquals(BossBar.Color.YELLOW, RaftCrewHud.color(.6, false));
        assertEquals(BossBar.Color.RED, RaftCrewHud.color(.3, false));
        assertEquals(BossBar.Color.RED, RaftCrewHud.color(1, true));
    }
}
