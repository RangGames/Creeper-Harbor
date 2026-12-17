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
}
