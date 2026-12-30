package wiki.creeper.harbor.shop.webhook;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlManager;

public final class PearlEndpoint implements AutoCloseable {
    private final HttpServer server;
    private final java.util.concurrent.ExecutorService executor =
            Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore slots = new Semaphore(8);
    private static final Gson JSON = new Gson();
    private static final String ROOT = "/internal/pearls/";

    @FunctionalInterface
    public interface Handler {
        Object run(String action, UUID player, String body) throws SQLException;
    }

    public static Handler handler(ShopRuntime rt, PearlManager pearls) {
        return (action, player, body) -> {
            if (action.equals("balance"))
                return rt.api().database().tx(c -> ShopRepository.wallet(c, player));
            var req = parse(player, body);
            var committed = pearls.runBlocking(tx -> WebPearls.execute(tx, action, req));
            if (!committed.applied().isEmpty())
                rt.tasks()
                        .main()
                        .execute(
                                () -> {
                                    pearls.afterCommit(committed);
                                    if (action.equals("grant"))
                                        rt.notifyPlayer(player, "PEARLS", req.won() / 10);
                                    else {
                                        var _ = pearls.refresh(player);
                                    }
                                });
            return committed.value();
        };
    }

    static WebPearls.Request parse(UUID player, String body) {
        var obj = JsonParser.parseString(body).getAsJsonObject();
        return new WebPearls.Request(
                player,
                UUID.fromString(obj.get("order").getAsString()),
                obj.get("payment").getAsString(),
                Long.parseLong(obj.get("won").getAsString()));
    }

    public PearlEndpoint(int port, String secret, Handler handler) throws IOException {
        if (!secret.matches("[A-Za-z0-9_-]{43,128}"))
            throw new IllegalArgumentException("Invalid web pearl token");
        var auth = ("Bearer " + secret).getBytes(StandardCharsets.UTF_8);
        server =
                HttpServer.create(
                        new InetSocketAddress(
                                java.net.InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port),
                        32);
        server.setExecutor(executor);
        server.createContext(
                ROOT,
                x -> {
                    try (x) {
                        var h = x.getRequestHeaders();
                        if (!"POST".equals(x.getRequestMethod())
                                || !MessageDigest.isEqual(
                                        auth,
                                        String.valueOf(h.getFirst("Authorization"))
                                                .getBytes(StandardCharsets.UTF_8))) {
                            respond(x, 403, "{}");
                            return;
                        }
                        String action = x.getRequestURI().getRawPath().substring(ROOT.length());
                        if (!Set.of("grant", "status", "balance", "hold", "release", "refunded")
                                .contains(action)) {
                            respond(x, 404, "{}");
                            return;
                        }
                        if (!slots.tryAcquire()) {
                            respond(x, 503, "{}");
                            return;
                        }
                        try {
                            byte[] raw = x.getRequestBody().readNBytes(2049);
                            if (raw.length > 2048) {
                                respond(x, 413, "{}");
                                return;
                            }
                            String body = new String(raw, StandardCharsets.UTF_8);
                            UUID player =
                                    UUID.fromString(
                                            JsonParser.parseString(body)
                                                    .getAsJsonObject()
                                                    .get("player")
                                                    .getAsString());
                            respond(x, 200, JSON.toJson(handler.run(action, player, body)));
                        } catch (IllegalArgumentException
                                | IllegalStateException
                                | com.google.gson.JsonParseException
                                | NullPointerException ex) {
                            respond(x, 409, "{}");
                        } catch (SQLException | RuntimeException ex) {
                            respond(x, 503, "{}");
                        } finally {
                            slots.release();
                        }
                    }
                });
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private static void respond(HttpExchange x, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(status, bytes.length);
        x.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(1);
        executor.shutdownNow();
    }
}
