package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class QnaGatewayTest {
    private static final String KEY = "t".repeat(40);
    private static final String PLAYER = "6de7c394-c304-4e67-ab5c-d1bca4e72eaa";
    private static final String BODY = "{\"text\":\"어디서 낚아요?\"}";
    private final AtomicInteger calls = new AtomicInteger();
    private final HttpClient client =
            HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private HttpServer upstream;
    private HttpServer front;
    private QnaGateway gateway;
    private String base;

    @BeforeEach
    void setup() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        upstream.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        calls.incrementAndGet();
                        var h = exchange.getRequestHeaders();
                        String input =
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8);
                        String echo =
                                exchange.getRequestMethod()
                                        + " "
                                        + exchange.getRequestURI()
                                        + " "
                                        + h.getFirst("X-Player-UUID")
                                        + " "
                                        + h.getFirst("X-Player-Name")
                                        + " "
                                        + h.getFirst("Idempotency-Key")
                                        + " "
                                        + h.getFirst("X-Qna-Moderator")
                                        + " "
                                        + h.getFirst("Cookie")
                                        + " "
                                        + h.getFirst("X-Moderator")
                                        + " "
                                        + input;
                        byte[] bytes = echo.getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.getResponseHeaders().set("Retry-After", "12");
                        exchange.getResponseHeaders().set("Set-Cookie", "private");
                        int status =
                                exchange.getRequestURI().getPath().endsWith("events") ? 429 : 200;
                        if (!("Bearer " + KEY).equals(h.getFirst("Authorization"))) status = 401;
                        exchange.sendResponseHeaders(status, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
        upstream.start();
        String fingerprint =
                HexFormat.of()
                        .formatHex(
                                MessageDigest.getInstance("SHA-256")
                                        .digest(KEY.getBytes(StandardCharsets.UTF_8)));
        gateway = new QnaGateway(upstream.getAddress().getPort(), fingerprint, 20);
        front = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        front.createContext(QnaGateway.PREFIX, gateway);
        front.start();
        base = "http://127.0.0.1:" + front.getAddress().getPort() + QnaGateway.PREFIX;
    }

    @AfterEach
    void close() {
        front.stop(0);
        gateway.close();
        upstream.stop(0);
        client.close();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(6));
    }

    private HttpResponse<String> send(HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder auth(String path) {
        return request(path).header("Authorization", "Bearer " + KEY);
    }

    @Test
    void forwardsOnlyWebsiteHeadersAndPreservesKoreanBody() throws Exception {
        var res =
                send(
                        auth("/questions")
                                .header("X-Player-Name", "Sea")
                                .header("X-Player-UUID", PLAYER)
                                .header("X-Qna-Moderator", "staff")
                                .header("Idempotency-Key", PLAYER)
                                .header("Cookie", "ignored")
                                .header("X-Moderator", "ignored")
                                .header("Content-Type", "application/json; charset=utf-8")
                                .POST(HttpRequest.BodyPublishers.ofString(BODY)));
        assertEquals(200, res.statusCode());
        assertEquals(
                "POST /v1/qna/questions " + PLAYER + " Sea " + PLAYER + " staff null null " + BODY,
                res.body());
        assertEquals("private, no-store", res.headers().firstValue("Cache-Control").orElseThrow());
        assertFalse(res.headers().firstValue("Set-Cookie").isPresent());
        assertEquals(1, calls.get());
    }

    @Test
    void allowsAllPublicContractsAndPreservesStatusAndQuery() throws Exception {
        for (String route :
                List.of("/options", "/openapi.json", "/questions", "/questions/7", "/reports")) {
            assertEquals(200, send(auth(route)).statusCode());
        }
        for (String route :
                List.of(
                        "/questions/7/answers",
                        "/questions/7/answers/3/accept",
                        "/questions/7/reports",
                        "/reports/2/resolve")) {
            assertEquals(
                    200, send(auth(route).POST(HttpRequest.BodyPublishers.noBody())).statusCode());
        }
        for (String route : List.of("/questions/7", "/questions/7/answers/3")) {
            assertEquals(200, send(auth(route).DELETE()).statusCode());
        }
        var res = send(auth("/events?after=70"));
        assertEquals(429, res.statusCode());
        assertEquals("12", res.headers().firstValue("Retry-After").orElseThrow());
        assertEquals(
                "GET /v1/qna/questions?q=%EC%A7%84%EC%A3%BC&size=20 null null null null null null ",
                send(auth("/questions?q=%EC%A7%84%EC%A3%BC&size=20")).body());
    }

    @Test
    void rejectsInvalidRequestsBeforeAnyUpstreamCall() throws Exception {
        assertEquals(401, send(request("/questions")).statusCode());
        assertEquals(
                401,
                send(request("/questions").header("Authorization", "Bearer " + "x".repeat(40)))
                        .statusCode());
        for (String route :
                List.of(
                        "/ask",
                        "/reload-docs",
                        "/health",
                        "/moderation/reports",
                        "/questions/7/delete",
                        "/questions/0")) {
            assertEquals(404, send(auth(route)).statusCode());
        }
        assertEquals(
                405,
                send(auth("/questions").PUT(HttpRequest.BodyPublishers.noBody())).statusCode());
        assertEquals(
                415,
                send(auth("/questions").POST(HttpRequest.BodyPublishers.ofString(BODY)))
                        .statusCode());
        assertEquals(
                413,
                send(auth("/questions").POST(HttpRequest.BodyPublishers.ofString("a".repeat(4097))))
                        .statusCode());
        assertEquals(
                422,
                send(auth("/questions")
                                .header("X-Player-Name", "One")
                                .header("X-Player-Name", "Two"))
                        .statusCode());
        assertEquals(0, calls.get());
        assertThrows(IllegalArgumentException.class, () -> new QnaGateway(40358, "", 60));
    }

    @Test
    void enforcesIndependentBudget() throws Exception {
        // A fixed minute window can roll over during the test.
        int status = 200;
        for (int i = 0; i < 41 && status == 200; i++) {
            status = send(auth("/options")).statusCode();
        }
        assertEquals(429, status);
        assertTrue(calls.get() >= 20 && calls.get() <= 40);
    }
}
