package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.*;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.db.PlayerLogBuffer;
import wiki.creeper.harbor.common.proxy.ProxyMessages.ChatMessage;
import wiki.creeper.harbor.common.util.Json;

class ChatRelayTest {
    @TempDir Path directory;
    final List<PlayerLogBuffer.Entry> rows = new ArrayList<>();
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
    final List<UUID> recipients = new ArrayList<>();
    final Map<UUID, Player> players = new HashMap<>();
    PlayerLogBuffer audit;
    ChatRelay chat;

    private Player player(UUID id, String name) {
        return (Player)
                Proxy.newProxyInstance(
                        Player.class.getClassLoader(),
                        new Class<?>[] {Player.class},
                        (self, m, args) ->
                                switch (m.getName()) {
                                    case "getUniqueId" -> id;
                                    case "getUsername" -> name;
                                    case "getCurrentServer" -> Optional.empty();
                                    case "sendMessage" -> {
                                        recipients.add(id);
                                        yield null;
                                    }
                                    default -> throw new UnsupportedOperationException(m.getName());
                                });
    }

    @BeforeEach
    void setup() {
        players.put(a, player(a, "Alice"));
        players.put(b, player(b, "Bob"));
        players.put(c, player(c, "Carol"));
        var local =
                (RegisteredServer)
                        Proxy.newProxyInstance(
                                RegisteredServer.class.getClassLoader(),
                                new Class<?>[] {RegisteredServer.class},
                                (self, m, args) -> List.of(players.get(a), players.get(b)));
        var proxy =
                (ProxyServer)
                        Proxy.newProxyInstance(
                                ProxyServer.class.getClassLoader(),
                                new Class<?>[] {ProxyServer.class},
                                (self, m, args) ->
                                        switch (m.getName()) {
                                            case "getPlayer" ->
                                                    Optional.ofNullable(
                                                            players.get((UUID) args[0]));
                                            case "getAllPlayers" -> players.values();
                                            case "getServer" -> Optional.of(local);
                                            default ->
                                                    throw new UnsupportedOperationException(
                                                            m.getName());
                                        });
        var config = ProxyConfig.load(Path.of("src/main/resources/harbor-proxy.yml")).orThrow();
        var text = new ProxyText(config.messages());
        var log = LoggerFactory.getLogger(ChatRelayTest.class);
        var sanctions = new SanctionService(proxy, null, text, null, log);
        audit = new PlayerLogBuffer(directory, log, rows::addAll);
        chat = new ChatRelay(proxy, config, text, sanctions, audit);
    }

    ChatMessage line(String channel, String message, UUID... targets) {
        return new ChatMessage(
                a, "Alice", "play", channel, message, List.of(targets), null, false, true);
    }

    @Test
    void audienceAndLogRowsAreIndependent() {
        chat.deliver(line("fleet", "must not broadcast"));
        assertTrue(recipients.isEmpty());
        chat.deliver(line("party", "party", a, c, c));
        assertEquals(Set.of(a, c), Set.copyOf(recipients));
        assertEquals(2, recipients.size());
        recipients.clear();
        chat.deliver(line("server", "local"));
        assertEquals(Set.of(a, b), Set.copyOf(recipients));
        recipients.clear();
        chat.deliver(line("global", "global"));
        assertEquals(Set.of(a, b, c), Set.copyOf(recipients));
        audit.flush();
        assertEquals(
                List.of("chat.party", "chat.server", "chat.global"),
                rows.stream().map(PlayerLogBuffer.Entry::action).toList());
        assertTrue(
                rows.stream().allMatch(row -> a.equals(row.uuid()) && "play".equals(row.server())));
    }

    @Test
    void whispersRepliesAndOfflineAttemptsHaveOneAuditRowAndNoBystanders() {
        chat.whisper(players.get(a), b, "귓속말 🐋");
        assertEquals(a, chat.lastPartner(b).orElseThrow());
        chat.whisper(players.get(b), a, "답장");
        assertEquals(List.of(b, a, a, b), recipients);
        players.remove(a);
        chat.whisper(players.get(b), a, "오프라인");
        audit.flush();
        assertEquals(3, rows.size());
        assertTrue(rows.stream().allMatch(row -> "chat.whisper".equals(row.action())));
        assertTrue(rows.getFirst().detail().contains("to=" + b));
        assertTrue(rows.getFirst().detail().endsWith("text=귓속말 🐋"));
        assertTrue(rows.getLast().detail().contains("status=offline"));
        assertFalse(recipients.contains(c));
    }

    @Test
    void missingWhispersDoNotChangeReplyPartnerOrBroadcast() {
        chat.missingWhisper(players.get(a), "Nobody", "어디야");
        audit.flush();
        assertEquals(List.of(a), recipients);
        assertTrue(chat.lastPartner(a).isEmpty());
        assertEquals(1, rows.size());
        assertEquals("status=offline name=Nobody text=어디야", rows.getFirst().detail());
    }

    @Test
    void legacyBackendsAndDisabledLoggingCannotDuplicateAudit() {
        var original = line("global", "old");
        var json = Json.GSON.toJsonTree(original).getAsJsonObject();
        json.remove("audit");
        var legacy = Json.GSON.fromJson(json, ChatMessage.class);
        assertFalse(legacy.audit());
        chat.deliver(legacy);
        assertEquals(3, recipients.size());
        audit.flush();
        assertTrue(rows.isEmpty());
    }

    @Test
    void spamDoesNotLeaveThePrivateAudience() {
        for (int i = 0; i < 3; i++) chat.whisper(players.get(a), b, "same");
        audit.flush();
        assertEquals(3, rows.size());
        assertTrue(rows.getLast().detail().contains("status=spam"));
        assertEquals(2, Collections.frequency(recipients, b));
        assertFalse(recipients.contains(c));
    }

    @Test
    void shutdownDrainsMessagesAndClosesSqlEvenWhenRedisTeardownFails() {
        chat.whisper(players.get(a), b, "마지막 귓속말");
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        assertTrue(rows.isEmpty());
        assertThrows(
                NoClassDefFoundError.class,
                () ->
                        HarborProxyPlugin.closeResources(
                                audit,
                                () -> {
                                    assertEquals(1, rows.size());
                                    assertTrue(rows.getFirst().detail().contains("마지막 귓속말"));
                                    throw new NoClassDefFoundError("Redis shutdown");
                                },
                                () -> closed.set(true)));
        assertTrue(closed.get());
        assertFalse(audit.needsFlush());
        audit.close();
        assertEquals(1, rows.size());
    }

    @Test
    void failedAuditAdmissionDoesNotSendAnUnloggedPrivateMessage() {
        audit.close();
        chat.whisper(players.get(a), b, "private");
        assertFalse(recipients.contains(b));
        assertTrue(chat.lastPartner(b).isEmpty());
    }
}
