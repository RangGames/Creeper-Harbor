package wiki.creeper.harbor.common.chat;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatChannelTest {
    @Test
    void everyRouteProducesDistinctRowsWithOriginAndLiteralBody() {
        UUID id = UUID.randomUUID();
        var actions = new HashSet<String>();
        var events = new HashSet<UUID>();
        for (var channel : ChatChannel.values()) {
            var row = channel.entry(id, "play", "room=123", "<red>text=바다</red>\n🐳");
            assertTrue(actions.add(row.action()));
            assertTrue(events.add(row.eventId()));
            assertTrue(row.action().startsWith("chat."));
            assertEquals("play", row.server());
            assertEquals("chat", row.category());
            assertEquals(id, row.uuid());
            assertEquals("room=123 text=<red>text=바다</red> 🐳", row.detail());
        }
        assertEquals(12, actions.size());
    }

    @Test
    void longTextEndsAtAWholeCodePoint() {
        String detail = ChatChannel.detail("", "a".repeat(1017) + "🐳xx");
        assertEquals("text=" + "a".repeat(1017) + "…", detail);
    }
}
