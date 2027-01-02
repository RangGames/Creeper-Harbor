package wiki.creeper.harbor.support;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.LedgerRecord;
import wiki.creeper.harbor.support.Links.*;

final class SupportTest {
    @TempDir Path dir;
    private static final Owner OWNER = new Owner("123456789", "111111111");
    private static final Owner OTHER = new Owner("123456789", "222222222");
    private static final Account PLAYER = new Account(UUID.randomUUID(), "TestPlayer");
    private static final String TOKEN = "x".repeat(64);
    private Links links;

    @BeforeEach
    void setup() throws Exception {
        links = new Links(dir.resolve("links.json"), Clock.systemUTC());
    }

    private Link link() throws Exception {
        var c = links.start(OWNER, "example");
        var p = links.enter(PLAYER, c.value());
        links.approve(p, true);
        return links.confirm(OWNER, c.challenge().id());
    }

    @Test
    void twoConfirmationsRequired() {
        var c = links.start(OWNER, "example");
        var p = links.enter(PLAYER, c.value());
        String id = c.challenge().id();
        assertThrows(Failure.class, () -> links.confirm(OWNER, id));
        links.approve(p, true);
        assertThrows(Failure.class, () -> links.status(OTHER, id));
        assertThrows(Failure.class, () -> links.approve(p, true));
        assertThrows(Failure.class, () -> links.enter(PLAYER, c.value()));
        links.cancel(OWNER, id);
        assertThrows(Failure.class, () -> links.confirm(OWNER, id));
    }

    @Test
    void replacementInvalidatesPrompt() {
        var p = links.enter(PLAYER, links.start(OWNER, "example").value());
        links.start(OWNER, "example");
        assertThrows(Failure.class, () -> links.approve(p, true));
    }

    @Test
    void failedAttemptsLimited() {
        for (int i = 0; i < 5; i++)
            assertEquals(
                    410, assertThrows(Failure.class, () -> links.enter(PLAYER, "wrong")).status);
        assertEquals(429, assertThrows(Failure.class, () -> links.enter(PLAYER, "wrong")).status);
    }

    @Test
    void linkedAccountIsExclusiveAndDurable() throws Exception {
        var l = link();
        assertThrows(Failure.class, () -> links.start(OWNER, "example"));
        var c = links.start(OTHER, "user");
        assertThrows(Failure.class, () -> links.enter(PLAYER, c.value()));
        String s = links.issue(OWNER, l.version(), "one", "quests");
        setup();
        assertEquals(l, links.find(PLAYER.player()).orElseThrow());
        assertThrows(Failure.class, () -> links.check(OWNER, s, "one", "quests"));
        links.revoke(OWNER, l.version());
        setup();
        assertTrue(links.current(OWNER).isEmpty());
    }

    @Test
    void sessionScope() throws Exception {
        var l = link();
        String s = links.issue(OWNER, l.version(), "one", "ledger");
        assertThrows(Failure.class, () -> links.check(OTHER, s, "one", "ledger"));
        assertThrows(Failure.class, () -> links.check(OWNER, s, "two", "ledger"));
        assertThrows(Failure.class, () -> links.check(OWNER, s, "one", "quests"));
        assertEquals(l, links.check(OWNER, s, "one", "ledger").link());
        links.revoke(OWNER, l.version());
        assertThrows(Failure.class, () -> links.check(OWNER, s, "one", "ledger"));
    }

    private SupportApi api(SupportApi.Reader reader) throws Exception {
        return new SupportApi(links, reader, TOKEN, OWNER.guild(), dir, 0, Runnable::run);
    }

    private static Map<String, String> fields() {
        return new HashMap<>(
                Map.of(
                        "guild_id",
                        OWNER.guild(),
                        "discord_id",
                        OWNER.discord(),
                        "request_id",
                        UUID.randomUUID().toString()));
    }

    @Test
    void revokeDuringRead() throws Exception {
        var l = link();
        var f = fields();
        f.put("ticket_id", "one");
        f.put("session", links.issue(OWNER, l.version(), "one", "ledger"));
        f.put("currency", "gold");
        try (var api =
                api(
                        (player, scope, currency, key, session) -> {
                            assertEquals(PLAYER.player(), player);
                            links.revoke(OWNER, l.version());
                            return Map.of("rows", List.of("private"));
                        })) {
            assertEquals(410, assertThrows(Failure.class, () -> api.dispatch("ledger", f)).status);
        }
    }

    @Test
    void badFieldsAndReplay() throws Exception {
        try (var api = api((a, b, c, d, e) -> Map.of())) {
            var f = fields();
            f.put("username", "example");
            f.put("uuid", UUID.randomUUID().toString());
            assertThrows(Failure.class, () -> api.dispatch("links/start", f));
            f.remove("uuid");
            assertTrue(api.dispatch("links/start", f).containsKey("code"));
            assertEquals(
                    409, assertThrows(Failure.class, () -> api.dispatch("links/start", f)).status);
        }
    }

    @Test
    void authenticatedHttp() throws Exception {
        try (var api = api((a, b, c, d, e) -> Map.of());
                var client = HttpClient.newHttpClient()) {
            var b =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + api.port()
                                                    + "/v1/support/health"))
                            .POST(HttpRequest.BodyPublishers.ofString("{}"));
            assertEquals(
                    401, client.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            b.header("Authorization", "Bearer " + TOKEN);
            assertEquals(
                    200, client.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(
                    400,
                    client.send(
                                    b.POST(HttpRequest.BodyPublishers.ofString("[]")).build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .statusCode());
        }
    }

    @Test
    void ledgerProjection() {
        var r =
                Records.transaction(
                        new LedgerRecord(
                                1,
                                Currency.GOLD,
                                -3,
                                15,
                                "UNKNOWN",
                                "secret",
                                Instant.EPOCH,
                                -25,
                                2));
        assertEquals("-3.25", r.get("delta"));
        assertEquals("15.02", r.get("balance_after"));
        assertFalse(r.containsValue("secret"));
        assertFalse(Records.visible("harbor:quest/hidden/test"));
        assertTrue(Records.visible("harbor:quest/main/ch0_drift"));
    }
}
