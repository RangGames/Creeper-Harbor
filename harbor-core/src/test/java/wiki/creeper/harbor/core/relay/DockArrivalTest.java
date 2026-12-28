package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;

class DockArrivalTest {
    private static final Balance CONFIG = Balance.of(Map.of("command_relay.main_servers", "play"));

    @Test
    void onlyDedicatedFreshDockCanReceiveTheTrip() {
        long now = 1_000_000;
        var island = new CommandDirectory.Source("island", ServerRole.MAIN, now);
        var play = new CommandDirectory.Source("play", ServerRole.MAIN, now);
        assertTrue(CommandDirectory.dockSource(List.of(island), "island", CONFIG, now));
        assertFalse(CommandDirectory.dockSource(List.of(play), "island", CONFIG, now));
        assertFalse(CommandDirectory.dockSource(List.of(island), "island", CONFIG, now + 600001));
        assertFalse(CommandDirectory.dockSource(List.of(island), "island", CONFIG, now - 1));
        assertFalse(
                CommandDirectory.dockSource(
                        List.of(new CommandDirectory.Source("island", ServerRole.LOBBY, now)),
                        "island",
                        CONFIG,
                        now));
        assertFalse(CommandDirectory.mainDestination("island", CONFIG));
        assertTrue(CommandDirectory.mainDestination("play", CONFIG));
    }

    @Test
    void commandsCannotBeInjectedAndEachAttemptHasItsOwnTicket() {
        String ticket = DockArrival.ticket("island");
        assertNotEquals(ticket, DockArrival.ticket("island"));
        var value = JsonParser.parseString(ticket).getAsJsonObject();
        assertEquals(2, value.size());
        assertTrue(DockArrival.matches(value, "island"));
        assertFalse(DockArrival.matches(value, "play"));
        value.addProperty("world", "harbor_islands");
        assertFalse(DockArrival.matches(value, "island"));
        value.remove("dockHome");
        assertFalse(DockArrival.matches(value, "island"));
    }
}
