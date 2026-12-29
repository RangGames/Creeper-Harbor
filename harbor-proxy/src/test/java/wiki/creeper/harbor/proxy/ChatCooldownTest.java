package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChatCooldownTest {
    @Test
    void retryAfterBlock() {
        var state = new ChatRelay.SenderState();
        var limits = new ProxyConfig.Chat(3, 3, 3, List.of(), true, 20000);
        var t = Instant.EPOCH;
        assertTrue(ChatRelay.allow(state, "test", t, limits));
        assertTrue(ChatRelay.allow(state, "test", t, limits));
        assertFalse(ChatRelay.allow(state, "test", t, limits));
        assertFalse(ChatRelay.allow(state, "new", t.plusSeconds(2), limits));
        assertTrue(ChatRelay.allow(state, "test", t.plusSeconds(3), limits));
        assertTrue(ChatRelay.allow(state, "test", t.plusSeconds(4), limits));
        assertTrue(ChatRelay.allow(state, "test", t.plusSeconds(8), limits));
    }
}
