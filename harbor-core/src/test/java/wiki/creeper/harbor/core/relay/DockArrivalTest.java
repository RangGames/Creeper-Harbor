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
        String ticket = DockArrival.PERSONAL.ticket("island");
        assertNotEquals(ticket, DockArrival.PERSONAL.ticket("island"));
        var value = JsonParser.parseString(ticket).getAsJsonObject();
        assertEquals(2, value.size());
        assertTrue(DockArrival.read(value, "island").isPresent());
        assertFalse(DockArrival.read(value, "play").isPresent());
        value.addProperty("world", "harbor_islands");
        assertFalse(DockArrival.read(value, "island").isPresent());
        value.remove("dockHome");
        assertFalse(DockArrival.read(value, "island").isPresent());
    }

    @Test
    void fleetArrivalPreservesOnlyAnAllowedDestination() {
        for (String line : List.of("선단 부두", "선단 방문 바다", "선단 방문 Blue_7")) {
            var dock = DockArrival.fleet(line).orElseThrow();
            var value = JsonParser.parseString(dock.ticket("island")).getAsJsonObject();
            var arrival = DockArrival.read(value, "island").orElseThrow();
            assertTrue(arrival.isFleet());
            assertEquals(line, arrival.command());
            assertFalse(value.toString().contains(line));
            assertTrue(DockArrival.read(value, "play").isEmpty());
            for (String bad : List.of("a", "선단 탈퇴", "바다\n", "/op", "abcdefghijkl", "추가 인자")) {
                value.addProperty("fleet", bad);
                assertTrue(DockArrival.read(value, "island").isEmpty());
            }
            value.addProperty("fleet", 123);
            assertTrue(DockArrival.read(value, "island").isEmpty());
        }
    }

    @Test
    void existingPersonalTicketsStillRouteHome() {
        var value = JsonParser.parseString(DockArrival.PERSONAL.ticket("island")).getAsJsonObject();
        var arrival = DockArrival.read(value, "island").orElseThrow();
        assertFalse(arrival.isFleet());
        assertEquals("부두 이동", arrival.command());
        value.addProperty("command", "선단 탈퇴");
        assertTrue(DockArrival.read(value, "island").isEmpty());
    }
}
