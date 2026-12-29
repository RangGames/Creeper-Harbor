package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FleetChannelTest {
    @Test
    void onlyExplicitPrefixesOverridePublicAndPartyRoutes() {
        var crew = FleetChannel.Selection.saved(UUID.randomUUID().toString());
        assertNull(FleetChannel.route(null, "안녕"));
        assertNull(FleetChannel.route(null, "abc@site"));
        assertEquals("안녕", FleetChannel.route(null, "@ 안녕 ").body());
        assertNull(FleetChannel.route(null, "!파티"));
        assertNull(FleetChannel.route(crew, "!파티"));
        assertEquals(crew, FleetChannel.route(crew, "안녕").selection());
        assertEquals(crew, FleetChannel.route(crew, "@안녕").selection());
        assertEquals("", FleetChannel.route(null, "@  ").body());
    }

    @Test
    void statusChecksTheLiveFleetEvenWhenTheSavedIdIsValid() {
        UUID first = UUID.randomUUID();
        var saved = FleetChannel.Selection.saved(first.toString());
        assertEquals("channel_restored", FleetChannel.status(saved, first));
        assertEquals("channel_changed", FleetChannel.status(saved, UUID.randomUUID()));
        assertEquals("channel_changed", FleetChannel.status(saved, null));
        assertEquals(
                "channel_changed",
                FleetChannel.status(FleetChannel.Selection.saved("broken"), null));
    }

    @Test
    void invalidOrChangingDestinationsStayPrivate() {
        var invalid = FleetChannel.Selection.saved("bad uuid");
        assertNull(invalid.fleet());
        var pending = new FleetChannel.Selection(null, true);
        for (var mode : java.util.List.of(invalid, pending)) {
            assertEquals(mode, FleetChannel.route(mode, "메시지").selection());
            assertEquals(mode, FleetChannel.route(mode, "@메시지").selection());
        }
    }
}
