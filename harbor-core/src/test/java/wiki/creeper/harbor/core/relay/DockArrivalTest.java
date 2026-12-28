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

    @Test
    void visitorRequestsNeverBecomeHomeOrFleetTrips() {
        for (String target :
                List.of(
                        "방문",
                        "방문 _Seagull7",
                        "방문 ZenE_",
                        "방문 1234567890123456",
                        "둘러보기",
                        "둘러보기 주간 2",
                        "둘러보기 3",
                        "둘러보기 방문",
                        "랜덤",
                        "목록",
                        "검색",
                        "검색 작은 섬",
                        "협업 2",
                        "순위",
                        "추천목록",
                        "최근")) {
            var dock = DockArrival.visit(target).orElseThrow();
            var value = JsonParser.parseString(dock.ticket("island")).getAsJsonObject();
            var decoded = DockArrival.read(value, "island").orElseThrow();
            assertFalse(decoded.isFleet());
            assertEquals("부두 " + target, decoded.command());
            assertTrue(DockArrival.read(value, "play").isEmpty());
            value.addProperty("fleet", "");
            assertTrue(DockArrival.read(value, "island").isEmpty());
        }
    }

    @Test
    void malformedVisitsAndManagementCannotUseVisitorTickets() {
        var value = JsonParser.parseString(DockArrival.PERSONAL.ticket("island")).getAsJsonObject();
        for (String target :
                List.of(
                        "",
                        "방문 ",
                        "방문 A B",
                        "방문 12345678901234567",
                        "방문 /op",
                        "방문자 추가 Test",
                        "차단 Test",
                        "방문 A\n",
                        "검색 a\n부두 확장",
                        "목록 추가",
                        "랜덤 3",
                        "둘러보기 0",
                        "둘러보기 -1",
                        "둘러보기 주간 2147483648",
                        "둘러보기 전체",
                        "둘러보기 인기 1 2")) {
            assertTrue(DockArrival.visit(target).isEmpty(), target);
            value.addProperty("visit", target);
            assertTrue(DockArrival.read(value, "island").isEmpty(), target);
        }
    }
}
