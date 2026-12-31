package wiki.creeper.harbor.shop.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlayerTeamsTest {
    @Test
    void onlyInsideIslandDock() {
        for (String server : java.util.List.of("play", "lobby", "instance", "limbo", "unknown")) {
            assertFalse(PlayerTeams.allowed(server, true));
            assertFalse(PlayerTeams.allowed(server, false));
        }
        assertFalse(PlayerTeams.allowed("island", false));
        assertTrue(PlayerTeams.allowed("island", true));
    }

    @Test
    void separateTeamsOnEntryAndExitPreserveOtherPlugins() {
        String outside = PlayerTeams.target("", false);
        String dock = PlayerTeams.target(outside, true);
        assertNotEquals(outside, dock);
        assertEquals(outside, PlayerTeams.target(dock, false));
        assertEquals(dock, PlayerTeams.target("", true));
        assertEquals("CMI", PlayerTeams.target("CMI", false));
        assertEquals("CMI", PlayerTeams.target("CMI", true));
    }
}
