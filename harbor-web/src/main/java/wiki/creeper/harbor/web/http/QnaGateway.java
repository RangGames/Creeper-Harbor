package wiki.creeper.harbor.web.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

/** Only the versioned website API. The game, model, and admin endpoints stay on loopback. */
final class QnaGateway implements HttpHandler, AutoCloseable {
    static final String PREFIX = "/v1/qna";
    private static final String ID = "[1-9][0-9]{0,15}";
    private static final String QUESTION = "/questions/" + ID;
    private static final String ANSWER = QUESTION + "/answers/" + ID;
    private static final Map<String, Pattern> ROUTES =
            Map.of(
                    "GET",
                            Pattern.compile(
                                    "/(?:options|events|openapi[.]json|reports|questions)|"
                                            + QUESTION),
                    "POST",
                            Pattern.compile(
                                    "/questions|"
                                            + QUESTION
                                            + "/(?:answers|reports)|"
                                            + ANSWER
                                            + "/accept|/reports/"
                                            + ID
                                            + "/resolve"),
                    "DELETE", Pattern.compile(QUESTION + "|" + ANSWER));
    private static final List<String> FORWARD =
            List.of(
                    "Authorization",
                    "X-Player-UUID",
                    "X-Player-Name",
                    "X-Qna-Moderator",
                    "Idempotency-Key");
    private static final int BODY_LIMIT = 4096;
    private final HttpClient client;
    private final String base;
    private final byte[] digest;
    private final RateLimiter limiter;
    private final Semaphore slots = new Semaphore(16);

    QnaGateway(int port, String fingerprint, int ratePerMinute) {
        this.digest = HexFormat.of().parseHex(fingerprint);
        if (port < 1024 || port > 65535 || digest.length != 32) {
            throw new IllegalArgumentException("Invalid QnA port or token digest");
        }
        this.base = "http://127.0.0.1:" + port;
        this.limiter = new RateLimiter(ratePerMinute);
        this.client =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .connectTimeout(Duration.ofSeconds(2))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    private boolean authenticated(String authorization) {
        if (!authorization.startsWith("Bearer ") || authorization.length() < 39) return false;
        try {
            byte[] key = authorization.substring(7).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(key));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getRequestHeaders();
            String auth = headers.getFirst("Authorization");
            if (auth == null || !authenticated(auth)) {
                error(exchange, 401, "unauthorized");
                return;
            }
            if (!limiter.allow("qna", System.currentTimeMillis())) {
                error(exchange, 429, "rate_limited");
                return;
            }
            URI target = exchange.getRequestURI();
            String path = target.getRawPath();
            String method = exchange.getRequestMethod();
            Pattern route = ROUTES.get(method);
            if (route == null) {
                error(exchange, 405, "method_not_allowed");
                return;
            }
            if (target.isAbsolute()
                    || target.getRawAuthority() != null
                    || target.getRawFragment() != null
                    || path == null
                    || !path.startsWith(PREFIX)
                    || !route.matcher(path.substring(PREFIX.length())).matches()) {
                error(exchange, 404, "not_found");
                return;
            }
            String query = target.getRawQuery();
            if (query != null && query.length() > 2048) {
                error(exchange, 414, "invalid");
                return;
            }
            if (!slots.tryAcquire()) {
                error(exchange, 503, "busy");
                return;
            }
            try {
                forward(
                        exchange,
                        method,
                        URI.create(base + path + (query == null ? "" : "?" + query)));
            } finally {
                slots.release();
            }
        }
    }

    private void forward(HttpExchange exchange, String method, URI destination) throws IOException {
        var headers = exchange.getRequestHeaders();
        HttpRequest.Builder request =
                HttpRequest.newBuilder(destination).timeout(Duration.ofSeconds(9));
        for (String key : FORWARD) {
            List<String> values = headers.get(key);
            if (values == null) continue;
            if (values.size() != 1 || values.getFirst().length() > 512) {
                error(exchange, 422, "invalid");
                return;
            }
            request.header(key, values.getFirst());
        }
        byte[] body = exchange.getRequestBody().readNBytes(BODY_LIMIT + 1);
        if (body.length > BODY_LIMIT) {
            error(exchange, 413, "body_size");
            return;
        }
        if (body.length > 0) {
            String type = headers.getFirst("Content-Type");
            if (!method.equals("POST")
                    || type == null
                    || !type.split(";", 2)[0].strip().equalsIgnoreCase("application/json")
                    || headers.containsKey("Content-Encoding")) {
                error(exchange, 415, "json_required");
                return;
            }
            request.header("Content-Type", "application/json");
        }
        request.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        HttpResponse<byte[]> response;
        try {
            response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException e) {
            error(exchange, 504, "qna_timeout");
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error(exchange, 503, "busy");
            return;
        } catch (IOException e) {
            error(exchange, 502, "qna_unavailable");
            return;
        }
        int status = response.statusCode();
        if (status >= 500
                || (status >= 300 && status < 400)
                || !response.headers()
                        .firstValue("Content-Type")
                        .orElse("")
                        .startsWith("application/json")) {
            error(exchange, 502, "qna_unavailable");
            return;
        }
        response.headers()
                .firstValue("Retry-After")
                .ifPresent(value -> exchange.getResponseHeaders().set("Retry-After", value));
        write(exchange, status, response.body());
    }

    private static void error(HttpExchange exchange, int status, String detail) throws IOException {
        write(
                exchange,
                status,
                ("{\"detail\":\"" + detail + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    private static void write(HttpExchange exchange, int status, byte[] bytes) throws IOException {
        var headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "private, no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var stream = exchange.getResponseBody()) {
            stream.write(bytes);
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}
