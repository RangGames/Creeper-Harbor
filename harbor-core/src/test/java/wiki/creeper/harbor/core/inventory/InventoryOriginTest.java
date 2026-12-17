package wiki.creeper.harbor.core.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static wiki.creeper.harbor.core.inventory.InventoryOrigin.LOCAL;
import static wiki.creeper.harbor.core.inventory.InventoryOrigin.SHARED;
import static wiki.creeper.harbor.core.inventory.InventoryOrigin.WAIT_FOR_MAIN;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.config.ServerRole;

class InventoryOriginTest {
    @Test
    void firstDepartureSavesLobbyRewardsBeforeMainJoins() {
        assertEquals(LOCAL, InventoryOrigin.select(ServerRole.LOBBY, false, false, false));
        assertEquals(SHARED, InventoryOrigin.select(ServerRole.MAIN, true, false, true));
        assertEquals(SHARED, InventoryOrigin.select(ServerRole.LOBBY, true, true, true));
    }

    @Test
    void emptyLobbyAndInstanceCannotReplaceLegacyInventory() {
        assertEquals(WAIT_FOR_MAIN, InventoryOrigin.select(ServerRole.LOBBY, false, false, true));
        assertEquals(WAIT_FOR_MAIN, InventoryOrigin.select(ServerRole.LOBBY, false, true, false));
        assertEquals(
                WAIT_FOR_MAIN, InventoryOrigin.select(ServerRole.INSTANCE, false, false, false));
        assertEquals(LOCAL, InventoryOrigin.select(ServerRole.MAIN, false, true, true));
        assertEquals(SHARED, InventoryOrigin.select(ServerRole.INSTANCE, true, false, false));
    }
}
