package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;

class CommandDirectoryTest {
    private static final long NOW = 1000000L;
    private static final Balance CONFIG =
            Balance.of(Map.of("command_relay.main_servers", "play, main-1"));

    private static boolean main(String server, long at) {
        return CommandDirectory.matches(
                List.of(new CommandDirectory.Source(server, ServerRole.MAIN, at)),
                ServerRole.MAIN,
                CONFIG,
                NOW);
    }

    @Test
    void onlyQueueDestinationsQualify() {
        assertTrue(main("play", NOW));
        assertTrue(main("main-1", NOW));
        assertFalse(main("island", NOW));
        assertFalse(main("play2", NOW));
        assertFalse(CommandDirectory.matches(List.of(), ServerRole.MAIN, CONFIG, NOW));
    }

    @Test
    void staleOrFutureSnapshotsCannotOfferTravel() {
        assertTrue(main("play", NOW - 300000));
        assertFalse(main("play", NOW - 600001));
        assertFalse(main("play", NOW + 1));
    }

    @Test
    void reverseRouteStillUsesLobbyCommands() {
        var sources = List.of(new CommandDirectory.Source("lobby", ServerRole.LOBBY, NOW));
        assertTrue(CommandDirectory.matches(sources, ServerRole.LOBBY, CONFIG, NOW));
        assertFalse(CommandDirectory.matches(sources, ServerRole.MAIN, CONFIG, NOW));
    }

    @Test
    void aSnapshotIsValidOnlyWithAFreshAcceptingHeartbeatOfTheSameRole() {
        var active = new CommandDirectory.Presence("main", NOW - 14_999L, true);
        assertTrue(active.active("main", NOW));
        assertFalse(active.active("main", NOW + 1));
        assertFalse(active.active("lobby", NOW));
        assertFalse(new CommandDirectory.Presence("main", NOW + 1, true).active("main", NOW));
        assertFalse(new CommandDirectory.Presence("main", NOW, false).active("main", NOW));
        var sources = List.of(new CommandDirectory.Source("play", ServerRole.MAIN, NOW));
        assertFalse(
                CommandDirectory.matches(sources, ServerRole.MAIN, CONFIG, NOW, ignored -> false));
        assertTrue(
                CommandDirectory.matches(
                        sources,
                        ServerRole.MAIN,
                        CONFIG,
                        NOW,
                        source -> active.active(source.role().key(), NOW)));
    }

    @Test
    void onlyAFreshEligibleDestinationCanRescueAnExpiredEntry() {
        var sources =
                List.of(
                        new CommandDirectory.Source("play", ServerRole.MAIN, NOW - 600_001L),
                        new CommandDirectory.Source("island", ServerRole.MAIN, NOW),
                        new CommandDirectory.Source("main-1", ServerRole.MAIN, NOW));
        assertFalse(
                CommandDirectory.matches(
                        sources,
                        ServerRole.MAIN,
                        CONFIG,
                        NOW,
                        source -> !source.server().equals("main-1")));
        assertTrue(
                CommandDirectory.matches(
                        sources,
                        ServerRole.MAIN,
                        CONFIG,
                        NOW,
                        source -> source.server().equals("main-1")));
    }
}
